package rs.sep.parking.session;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import rs.sep.parking.account.ParkingAccount;
import rs.sep.parking.account.ParkingAccountRepository;
import rs.sep.parking.payment.PspClient;
import rs.sep.parking.vehicle.ParkingVehicle;
import rs.sep.parking.vehicle.ParkingVehicleRepository;
import rs.sep.parking.zone.ParkingZone;
import rs.sep.parking.zone.ParkingZoneRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ParkingSessionService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ParkingSessionService.class);

    private static final Collection<ParkingSessionStatus> UNAVAILABLE_VEHICLE_STATUSES =
            List.of(ParkingSessionStatus.WAITING_FOR_PAYMENT, ParkingSessionStatus.ACTIVE);

    /** Koliko se ceka pre zatvaranja naloga za koji PSP ne zna (isto pravilo kao za produzenje). */
    private static final Duration ABANDON_AFTER = Duration.ofMinutes(2);

    private final ParkingAccountRepository accounts;
    private final ParkingVehicleRepository vehicles;
    private final ParkingZoneRepository zones;
    private final ParkingSessionRepository sessions;
    private final ParkingExtensionRepository extensions;
    private final TransactionTemplate tx;
    private final Clock clock;

    public ParkingSessionService(ParkingAccountRepository accounts, ParkingVehicleRepository vehicles,
                                 ParkingZoneRepository zones, ParkingSessionRepository sessions,
                                 ParkingExtensionRepository extensions, TransactionTemplate tx,
                                 Clock clock) {
        this.accounts = accounts;
        this.vehicles = vehicles;
        this.zones = zones;
        this.sessions = sessions;
        this.extensions = extensions;
        this.tx = tx;
        this.clock = clock;
    }

    @Transactional
    public ParkingVehicle addVehicle(String email, String rawLicensePlate) {
        ParkingAccount account = account(email);
        String licensePlate = normalizePlate(rawLicensePlate);
        if (vehicles.existsByAccountIdAndLicensePlate(account.getId(), licensePlate)) {
            throw new IllegalArgumentException("Ovo vozilo je već dodato na vaš nalog.");
        }
        return vehicles.save(new ParkingVehicle(account, licensePlate, clock.instant()));
    }

    /**
     * Kupovina parkinga: registarska oznaka se unosi direktno (npr. placa se za tudji auto). Ako vozilo jos nije
     * na nalogu, dodaje se automatski, pa korisnik ne mora prvo posebno da ga cuva.
     */
    @Transactional
    public ParkingSession createPendingSession(String email, String rawLicensePlate, String zoneCode,
                                              int durationMinutes) {
        ParkingAccount account = account(email);
        String licensePlate = normalizePlate(rawLicensePlate);
        UUID vehicleId = vehicles.findByAccountIdAndLicensePlate(account.getId(), licensePlate)
                .orElseGet(() -> vehicles.saveAndFlush(new ParkingVehicle(account, licensePlate, clock.instant())))
                .getId();
        ParkingVehicle vehicle = vehicles.findByIdAndAccountEmailForUpdate(vehicleId, email)
                .orElseThrow(() -> new IllegalArgumentException("Izabrano vozilo nije na vašem nalogu."));
        ParkingZone zone = zones.findByCodeAndActiveTrue(zoneCode)
                .orElseThrow(() -> new IllegalArgumentException("Izabrana parking zona nije dostupna."));
        BigDecimal amount = ParkingPricing.calculate(zone, durationMinutes);
        sessions.expirePast(email, clock.instant());
        if (sessions.existsByVehicleIdAndStatusIn(vehicleId, UNAVAILABLE_VEHICLE_STATUSES)) {
            throw new IllegalArgumentException("Za ovo vozilo već postoji aktivna ili nezavršena parking sesija.");
        }
        // Sesija je mozda istekla, ali uplata produzenja koja je u toku moze ponovo da je aktivira
        if (extensions.existsBySessionVehicleIdAndStatus(vehicleId, ParkingExtensionStatus.WAITING_FOR_PAYMENT)) {
            throw new IllegalArgumentException("Za ovo vozilo je u toku plaćanje produženja. Sačekajte ishod.");
        }

        String merchantOrderId = "PARK-" + UUID.randomUUID();
        return sessions.save(new ParkingSession(account, vehicle, zone, merchantOrderId, durationMinutes, amount,
                clock.instant()));
    }

    @Transactional(readOnly = true)
    public BigDecimal quote(String zoneCode, int durationMinutes) {
        ParkingZone zone = zones.findByCodeAndActiveTrue(zoneCode)
                .orElseThrow(() -> new IllegalArgumentException("Izabrana parking zona nije dostupna."));
        return ParkingPricing.calculate(zone, durationMinutes);
    }

    /**
     * PSP se poziva van transakcije baze. Red se zatim zakljucava i menja samo ako nalog i dalje ceka uplatu, pa
     * inicijalizacija ne moze da pregazi ishod koji je u medjuvremenu stigao webhook-om ili proverom statusa.
     */
    public ParkingSession initializePayment(UUID sessionId, String email, PspClient psp) {
        ParkingSession session = sessions.findByIdAndAccountEmail(sessionId, email)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        if (session.getStatus() != ParkingSessionStatus.WAITING_FOR_PAYMENT) {
            throw new IllegalArgumentException("Plaćanje za ovaj parking nalog više nije moguće.");
        }
        PspClient.InitResponse response = psp.initialize(session);
        return tx.execute(status -> {
            ParkingSession locked = sessions.findByIdForUpdate(sessionId).orElseThrow();
            if (locked.getStatus() != ParkingSessionStatus.WAITING_FOR_PAYMENT) {
                throw new IllegalArgumentException("Plaćanje za ovaj parking nalog više nije moguće.");
            }
            locked.paymentInitialized(UUID.fromString(response.paymentId()), response.paymentUrl());
            return locked;
        });
    }

    /** PSP ne zna za ovaj nalog. Ako placanje ni posle nekog vremena nije pokrenuto, nalog se zatvara. */
    @Transactional
    public void abandonIfNeverStarted(String merchantOrderId) {
        ParkingSession session = sessions.findByMerchantOrderIdForUpdate(merchantOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        if (session.getCreatedAt().plus(ABANDON_AFTER).isBefore(clock.instant())) {
            session.abandon();
        }
    }

    @Transactional(readOnly = true)
    public ParkingSession findByOrderId(String merchantOrderId, String email) {
        return sessions.findByMerchantOrderId(merchantOrderId)
                .filter(session -> session.getAccount().getEmail().equals(email))
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
    }

    @Transactional(readOnly = true)
    public ParkingSession findById(UUID sessionId, String email) {
        return sessions.findByIdAndAccountEmail(sessionId, email)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
    }

    @Transactional
    public void recordPaymentStatus(String merchantOrderId, String paymentStatus) {
        recordPaymentStatus(merchantOrderId, paymentStatus, null);
    }

    /**
     * Ishod koji je javio PSP (webhook ili provera statusa). Pre upisa se proverava da se odnosi bas na ovaj
     * nalog: isti PSP paymentId, isti iznos i valuta. Tako se parking ne moze aktivirati potvrdom za neku
     * drugu (npr. jeftiniju) transakciju.
     *
     * @return true ako je status naloga promenjen
     */
    @Transactional
    public boolean recordPaymentStatus(PspClient.PaymentStatus payment) {
        ParkingSession session = sessions.findByMerchantOrderIdForUpdate(payment.merchantOrderId())
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        if (!session.matchesPayment(payment.paymentId(), payment.amount(), payment.currency())) {
            log.error("Status PSP-a za nalog {} ne odgovara nalogu (iznos {} {}, paymentId {}); status se ne menja",
                    payment.merchantOrderId(), payment.amount(), payment.currency(), payment.paymentId());
            return false;
        }
        return session.recordPayment(payment.status(), payment.globalTransactionId(), clock.instant());
    }

    @Transactional
    public boolean recordPaymentStatus(String merchantOrderId, String paymentStatus, String globalTransactionId) {
        ParkingSession session = sessions.findByMerchantOrderIdForUpdate(merchantOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        return session.recordPayment(paymentStatus, globalTransactionId, clock.instant());
    }

    /** Parking nalozi napravljeni pre vise od {@code olderThan} za koje ishod jos nije stigao. */
    @Transactional(readOnly = true)
    public List<String> ordersWaitingForPayment(Duration olderThan) {
        return sessions.findWaitingOrderIdsCreatedBefore(clock.instant().minus(olderThan));
    }

    @Transactional(readOnly = true)
    public List<ParkingVehicle> vehiclesFor(String email) {
        return vehicles.findAllByAccountEmailOrderByCreatedAtDesc(email);
    }

    @Transactional
    public List<ParkingSession> sessionsFor(String email) {
        sessions.expirePast(email, clock.instant());
        return sessions.findAllByAccountEmailOrderByCreatedAtDesc(email);
    }

    /** Jedna stranica istorije parking sesija (stranice se broje od 0). */
    @Transactional
    public Page<ParkingSession> sessionsFor(String email, int page, int size) {
        sessions.expirePast(email, clock.instant());
        return sessions.findByAccountEmailOrderByCreatedAtDesc(email, PageRequest.of(Math.max(page, 0), size));
    }

    private static String normalizePlate(String rawLicensePlate) {
        String licensePlate = rawLicensePlate == null ? ""
                : rawLicensePlate.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!licensePlate.matches("[A-Z0-9-]{2,12}")) {
            throw new IllegalArgumentException("Registracija mora imati 2-12 slova, cifara ili crtica.");
        }
        return licensePlate;
    }

    private ParkingAccount account(String email) {
        return accounts.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Korisnički nalog nije pronađen."));
    }
}
