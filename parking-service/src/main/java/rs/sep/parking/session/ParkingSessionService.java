package rs.sep.parking.session;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import rs.sep.parking.account.ParkingAccount;
import rs.sep.parking.account.ParkingAccountRepository;
import rs.sep.parking.payment.PspClient;
import rs.sep.parking.vehicle.ParkingVehicle;
import rs.sep.parking.vehicle.ParkingVehicleRepository;
import rs.sep.parking.zone.ParkingZone;
import rs.sep.parking.zone.ParkingZoneRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class ParkingSessionService {

    private static final Collection<ParkingSessionStatus> UNAVAILABLE_VEHICLE_STATUSES =
            List.of(ParkingSessionStatus.WAITING_FOR_PAYMENT, ParkingSessionStatus.ACTIVE);

    private final ParkingAccountRepository accounts;
    private final ParkingVehicleRepository vehicles;
    private final ParkingZoneRepository zones;
    private final ParkingSessionRepository sessions;
    private final Clock clock;

    public ParkingSessionService(ParkingAccountRepository accounts, ParkingVehicleRepository vehicles,
                                 ParkingZoneRepository zones, ParkingSessionRepository sessions, Clock clock) {
        this.accounts = accounts;
        this.vehicles = vehicles;
        this.zones = zones;
        this.sessions = sessions;
        this.clock = clock;
    }

    @Transactional
    public ParkingVehicle addVehicle(String email, String rawLicensePlate) {
        ParkingAccount account = account(email);
        String licensePlate = rawLicensePlate.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!licensePlate.matches("[A-Z0-9-]{2,12}")) {
            throw new IllegalArgumentException("Registracija mora imati 2-12 slova, cifara ili crtica.");
        }
        if (vehicles.existsByAccountIdAndLicensePlate(account.getId(), licensePlate)) {
            throw new IllegalArgumentException("Ovo vozilo je već dodato na vaš nalog.");
        }
        return vehicles.save(new ParkingVehicle(account, licensePlate, clock.instant()));
    }

    @Transactional
    public ParkingSession createPendingSession(String email, UUID vehicleId, String zoneCode, int durationMinutes) {
        ParkingAccount account = account(email);
        ParkingVehicle vehicle = vehicles.findByIdAndAccountEmailForUpdate(vehicleId, email)
                .orElseThrow(() -> new IllegalArgumentException("Izabrano vozilo nije na vašem nalogu."));
        ParkingZone zone = zones.findByCodeAndActiveTrue(zoneCode)
                .orElseThrow(() -> new IllegalArgumentException("Izabrana parking zona nije dostupna."));
        BigDecimal amount = ParkingPricing.calculate(zone, durationMinutes);
        sessions.findAllByVehicleIdAndStatus(vehicleId, ParkingSessionStatus.ACTIVE)
                .forEach(session -> session.expireIfPast(clock.instant()));
        if (sessions.existsByVehicleIdAndStatusIn(vehicleId, UNAVAILABLE_VEHICLE_STATUSES)) {
            throw new IllegalArgumentException("Za ovo vozilo već postoji aktivna ili nezavršena parking sesija.");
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

    @Transactional
    public ParkingSession initializePayment(UUID sessionId, String email, PspClient psp) {
        ParkingSession session = sessions.findByIdAndAccountEmail(sessionId, email)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        if (session.getStatus() != ParkingSessionStatus.WAITING_FOR_PAYMENT) {
            throw new IllegalArgumentException("Plaćanje za ovaj parking nalog više nije moguće.");
        }
        PspClient.InitResponse response = psp.initialize(session);
        session.paymentInitialized(UUID.fromString(response.paymentId()), response.paymentUrl());
        return session;
    }

    @Transactional(readOnly = true)
    public ParkingSession findByOrderId(String merchantOrderId, String email) {
        return sessions.findByMerchantOrderId(merchantOrderId)
                .filter(session -> session.getAccount().getEmail().equals(email))
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
    }

    @Transactional
    public void recordPaymentStatus(String merchantOrderId, String paymentStatus) {
        ParkingSession session = sessions.findByMerchantOrderIdForUpdate(merchantOrderId)
                .orElseThrow(() -> new IllegalArgumentException("Parking nalog nije pronađen."));
        session.recordPayment(paymentStatus, clock.instant());
    }

    @Transactional(readOnly = true)
    public List<ParkingVehicle> vehiclesFor(String email) {
        return vehicles.findAllByAccountEmailOrderByCreatedAtDesc(email);
    }

    @Transactional
    public List<ParkingSession> sessionsFor(String email) {
        List<ParkingSession> accountSessions = sessions.findAllByAccountEmailOrderByCreatedAtDesc(email);
        accountSessions.forEach(session -> session.expireIfPast(clock.instant()));
        return accountSessions;
    }

    private ParkingAccount account(String email) {
        return accounts.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("Korisnički nalog nije pronađen."));
    }
}
