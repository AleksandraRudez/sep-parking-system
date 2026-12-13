package rs.sep.parking.session;

import org.junit.jupiter.api.Test;
import rs.sep.parking.account.ParkingAccount;
import rs.sep.parking.vehicle.ParkingVehicle;
import rs.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParkingSessionTest {

    @Test
    void storesGlobalTransactionIdFromSuccessfulPayment() {
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        ParkingSession session = newSession(createdAt);

        assertFalse(session.recordPayment("PENDING", null, createdAt.plusSeconds(10)));
        assertNull(session.getGlobalTransactionId());
        assertTrue(session.recordPayment("SUCCESS", "GT-123", createdAt.plusSeconds(30)));
        assertEquals("GT-123", session.getGlobalTransactionId());
    }

    @Test
    void activatesOnceOnlyAfterSuccessfulPayment() {
        Instant createdAt = Instant.parse("2026-12-01T10:00:00Z");
        Instant paidAt = createdAt.plusSeconds(30);
        ParkingSession session = newSession(createdAt);

        assertTrue(session.recordPayment("SUCCESS", paidAt));
        assertEquals(ParkingSessionStatus.ACTIVE, session.getStatus());
        assertEquals(paidAt, session.getStartedAt());
        assertEquals(paidAt.plusSeconds(3600), session.getExpiresAt());
        assertFalse(session.recordPayment("SUCCESS", paidAt.plusSeconds(10)));
        assertEquals(paidAt, session.getStartedAt());
    }

    @Test
    void failedPaymentDoesNotActivateParking() {
        ParkingSession session = newSession(Instant.parse("2026-12-01T10:00:00Z"));

        assertTrue(session.recordPayment("FAILED", Instant.parse("2026-12-01T10:01:00Z")));
        assertEquals(ParkingSessionStatus.PAYMENT_FAILED, session.getStatus());
        assertNull(session.getStartedAt());
        assertFalse(session.recordPayment("SUCCESS", Instant.parse("2026-12-01T10:02:00Z")));
        assertEquals(ParkingSessionStatus.PAYMENT_FAILED, session.getStatus());
    }

    @Test
    void expiresActiveSessionAtItsExpiryTime() {
        Instant startedAt = Instant.parse("2026-12-01T10:00:00Z");
        ParkingSession session = newSession(startedAt);
        session.recordPayment("SUCCESS", startedAt);

        session.expireIfPast(startedAt.plusSeconds(3599));
        assertEquals(ParkingSessionStatus.ACTIVE, session.getStatus());
        session.expireIfPast(startedAt.plusSeconds(3600));
        assertEquals(ParkingSessionStatus.EXPIRED, session.getStatus());
    }

    private ParkingSession newSession(Instant createdAt) {
        ParkingAccount account = new ParkingAccount("driver@example.com", "hash", createdAt);
        ParkingVehicle vehicle = new ParkingVehicle(account, "BG123AB", createdAt);
        ParkingZone zone = new ParkingZone("A", "Zona A", new BigDecimal("60.00"), 120, true);
        return new ParkingSession(account, vehicle, zone, "PARK-order", 60, new BigDecimal("60.00"), createdAt);
    }

    @Test
    void calculatesProportionalPriceAndRejectsZoneLimitViolation() {
        ParkingZone zone = new ParkingZone("A", "Zona A", new BigDecimal("80.00"), 120, true);

        assertEquals(new BigDecimal("20.00"), ParkingPricing.calculate(zone, 15));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> ParkingPricing.calculate(zone, 135));
    }

    @Test
    void rejectsDurationOutsideFifteenMinuteSteps() {
        ParkingZone zone = new ParkingZone("A", "Zona A", new BigDecimal("80.00"), 120, true);

        assertEquals(new BigDecimal("40.00"), ParkingPricing.calculate(zone, 30));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> ParkingPricing.calculate(zone, 17));
    }

    @Test
    void sessionStoresCurrencyAndAcceptsOnlyMatchingPayment() {
        ParkingSession session = newSession(Instant.parse("2026-12-14T10:00:00Z"));

        assertEquals("RSD", session.getCurrency());
        org.junit.jupiter.api.Assertions.assertTrue(session.matchesPayment(null, new BigDecimal("60.00"), "RSD"));
        org.junit.jupiter.api.Assertions.assertFalse(session.matchesPayment(null, new BigDecimal("60.00"), "EUR"));
        org.junit.jupiter.api.Assertions.assertFalse(session.matchesPayment(null, new BigDecimal("1.00"), "RSD"));
    }
}
