package rs.sep.parking.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import rs.sep.parking.payment.PspClient;
import rs.sep.parking.vehicle.ParkingVehicleRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Produzenje aktivne parking sesije.
 * <p>
 * Istovremeni zahtevi: redovi se uvek zakljucavaju istim redom (vozilo, sesija, produzenje), pa dva zahteva za
 * istu sesiju idu jedan za drugim, a sesija ima najvise jedno zapoceto produzenje.
 * <p>
 * Istek tokom placanja: vazi trenutak kada je produzenje zapoceto. Ako je sesija tada bila aktivna, uspesna
 * uplata produzava sesiju od starog vremena isteka i kada potvrda stigne kasnije. Ako bi i novi istek vec
 * prosao, kupac od produzenja nema nista, pa se ono oznacava za povracaj novca.
 */
@Service
public class ParkingExtensionService {

    private static final Logger log = LoggerFactory.getLogger(ParkingExtensionService.class);
    private static final String NOT_FOUND = "Parking nalog nije pronađen.";
    /** Koliko se ceka pre zatvaranja produzenja za koje PSP ne zna. */
    private static final Duration ABANDON_AFTER = Duration.ofMinutes(2);

    private final ParkingExtensionRepository extensions;
    private final ParkingSessionRepository sessions;
    private final ParkingVehicleRepository vehicles;
    private final PspClient psp;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final ZoneId timeZone;

    public ParkingExtensionService(ParkingExtensionRepository extensions, ParkingSessionRepository sessions,
                                   ParkingVehicleRepository vehicles, PspClient psp, TransactionTemplate tx,
                                   Clock clock, @Value("${parking.time-zone:Europe/Belgrade}") String timeZone) {
        this.extensions = extensions;
        this.sessions = sessions;
        this.vehicles = vehicles;
        this.psp = psp;
        this.tx = tx;
        this.clock = clock;
        this.timeZone = ZoneId.of(timeZone);
    }

    /** Podaci za stranicu produzenja: sva dozvoljena trajanja sa cenom i novim vremenom isteka. */
    @Transactional(readOnly = true)
    public Offer offer(UUID sessionId, String email) {
        ParkingSession session = sessions.findWithDetailsByIdAndAccountEmail(sessionId, email)
                .orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
        ExtensionCheck check = check(session);
        List<Option> options = new ArrayList<>();
        for (int minutes = ParkingPricing.DURATION_STEP_MINUTES; minutes <= check.maxMinutes();
             minutes += ParkingPricing.DURATION_STEP_MINUTES) {
            options.add(new Option(minutes, ParkingPricing.calculate(session.getZone(), minutes),
                    session.getExpiresAt().plusSeconds(minutes * 60L)));
        }
        boolean waiting = extensions.findBySessionIdAndStatus(sessionId, ParkingExtensionStatus.WAITING_FOR_PAYMENT)
                .isPresent();
        return new Offer(session, check, options, waiting);
    }

    /** Produzenja i dozvole za sesije prikazane na pocetnoj stranici. */
    @Transactional(readOnly = true)
    public Map<UUID, SessionExtensions> forSessions(Collection<ParkingSession> shown) {
        Map<UUID, List<ParkingExtension>> bySession = extensions
                .findAllBySessionIdInOrderByCreatedAt(shown.stream().map(ParkingSession::getId).toList()).stream()
                .collect(Collectors.groupingBy(extension -> extension.getSession().getId()));
        return shown.stream().collect(Collectors.toMap(ParkingSession::getId, session -> {
            List<ParkingExtension> history = bySession.getOrDefault(session.getId(), List.of());
            boolean waiting = history.stream().anyMatch(ParkingExtension::isWaiting);
            int used = (int) history.stream()
                    .filter(extension -> extension.getStatus() == ParkingExtensionStatus.APPLIED).count();
            boolean allowed = !waiting
                    && ParkingExtensionPolicy.check(session, used, clock.instant(), timeZone).allowed();
            return new SessionExtensions(history, waiting, allowed);
        }));
    }

    /**
     * Zapocinje produzenje i inicijalizuje placanje. Ponovljen isti zahtev (dvostruki klik) nastavlja vec
     * zapoceto produzenje, pa kupac ne moze da plati dva puta.
     *
     * @return adresa PSP stranice za placanje
     */
    public String start(UUID sessionId, String email, int minutes) {
        ParkingExtension extension = tx.execute(status -> create(sessionId, email, minutes));
        return initializePayment(extension);
    }

    /** Nastavak placanja vec zapocetog produzenja. */
    public String resume(UUID sessionId, String email) {
        ParkingExtension extension = tx.execute(status -> {
            sessions.findVehicleId(sessionId, email).orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
            ParkingExtension waiting = extensions
                    .findBySessionIdAndStatus(sessionId, ParkingExtensionStatus.WAITING_FOR_PAYMENT)
                    .orElseThrow(() -> new IllegalArgumentException("Nema započetog produženja za ovu sesiju."));
            // Bez PSP transakcije placanje jos nije pokrenuto, pa posle isteka ne moze ni da se pokrene
            if (waiting.getPspPaymentId() == null
                    && !waiting.getSession().getExpiresAt().isAfter(clock.instant())) {
                throw new IllegalArgumentException("Parking sesija je istekla, produženje više nije moguće.");
            }
            return waiting;
        });
        return initializePayment(extension);
    }

    private ParkingExtension create(UUID sessionId, String email, int minutes) {
        UUID vehicleId = sessions.findVehicleId(sessionId, email)
                .orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
        vehicles.findByIdAndAccountEmailForUpdate(vehicleId, email)
                .orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
        ParkingSession session = sessions.findByIdForUpdate(sessionId).orElseThrow();

        var waiting = extensions.findBySessionIdAndStatus(sessionId, ParkingExtensionStatus.WAITING_FOR_PAYMENT);
        if (waiting.isPresent()) {
            if (waiting.get().getDurationMinutes() == minutes) {
                return waiting.get();
            }
            throw new IllegalArgumentException("Produženje ove sesije je već započeto. Nastavite to plaćanje.");
        }
        ExtensionCheck check = check(session);
        if (!check.allowed()) {
            throw new IllegalArgumentException(check.reason());
        }
        if (minutes > check.maxMinutes()) {
            throw new IllegalArgumentException("Sesija može da se produži za najviše " + check.maxMinutes()
                    + " minuta.");
        }
        BigDecimal amount = ParkingPricing.calculate(session.getZone(), minutes);
        return extensions.save(new ParkingExtension(session, minutes, amount, clock.instant()));
    }

    /** PSP se poziva van transakcije baze, da sporo PSP ne bi drzalo zakljucane redove. */
    private String initializePayment(ParkingExtension extension) {
        if (extension.getPaymentUrl() != null) {
            return extension.getPaymentUrl();
        }
        PspClient.InitResponse response = psp.initialize(extension.getAmount(), extension.getCurrency(),
                extension.getMerchantOrderId());
        return tx.execute(status -> {
            ParkingExtension locked = extensions.findByMerchantOrderIdForUpdate(extension.getMerchantOrderId())
                    .orElseThrow();
            if (!locked.isWaiting()) {
                throw new IllegalArgumentException("Plaćanje ovog produženja više nije moguće.");
            }
            locked.paymentInitialized(UUID.fromString(response.paymentId()), response.paymentUrl());
            return response.paymentUrl();
        });
    }

    /**
     * Ishod koji je javio PSP (webhook ili provera statusa).
     *
     * @return true ako je status produzenja promenjen
     */
    @Transactional
    public boolean recordPaymentStatus(PspClient.PaymentStatus payment) {
        ParkingExtension extension = lockWithSession(payment.merchantOrderId());
        if (!extension.matchesPayment(payment.paymentId(), payment.amount(), payment.currency())) {
            log.error("Status PSP-a za produzenje {} ne odgovara nalogu (iznos {} {}, paymentId {}); ne menja se",
                    payment.merchantOrderId(), payment.amount(), payment.currency(), payment.paymentId());
            return false;
        }
        boolean changed = extension.recordPayment(payment.status(), payment.globalTransactionId(), clock.instant());
        if (changed && extension.getStatus() == ParkingExtensionStatus.REFUND_REQUIRED) {
            log.error("Produzenje {} je placeno, ali sesija nije produzena: potreban povracaj {} {}",
                    extension.getMerchantOrderId(), extension.getAmount(), extension.getCurrency());
        }
        return changed;
    }

    /** PSP ne zna za ovaj nalog. Ako placanje ni posle nekog vremena nije pokrenuto, produzenje se zatvara. */
    @Transactional
    public void abandonIfNeverStarted(String merchantOrderId) {
        ParkingExtension extension = lockWithSession(merchantOrderId);
        Instant now = clock.instant();
        if (extension.getCreatedAt().plus(ABANDON_AFTER).isBefore(now)) {
            extension.abandon(now);
        }
    }

    @Transactional(readOnly = true)
    public List<String> ordersWaitingForPayment(Duration olderThan) {
        return extensions.findWaitingOrderIdsCreatedBefore(clock.instant().minus(olderThan));
    }

    @Transactional(readOnly = true)
    public ParkingExtension findByOrderId(String merchantOrderId, String email) {
        return extensions.findByMerchantOrderIdAndSessionAccountEmail(merchantOrderId, email)
                .orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
    }

    private ParkingExtension lockWithSession(String merchantOrderId) {
        UUID sessionId = extensions.findSessionIdByOrderId(merchantOrderId)
                .orElseThrow(() -> new IllegalArgumentException(NOT_FOUND));
        sessions.findByIdForUpdate(sessionId).orElseThrow();
        return extensions.findByMerchantOrderIdForUpdate(merchantOrderId).orElseThrow();
    }

    private ExtensionCheck check(ParkingSession session) {
        int used = (int) extensions.countBySessionIdAndStatus(session.getId(), ParkingExtensionStatus.APPLIED);
        return ParkingExtensionPolicy.check(session, used, clock.instant(), timeZone);
    }

    public record Option(int minutes, BigDecimal amount, Instant newExpiresAt) {
    }

    public record Offer(ParkingSession session, ExtensionCheck check, List<Option> options, boolean waiting) {
    }

    public record SessionExtensions(List<ParkingExtension> history, boolean waiting, boolean allowed) {
    }
}
