package rs.sep.parking.session;

import org.junit.jupiter.api.Test;
import rs.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ParkingExtensionTest {

    private static final Instant START = Instant.parse("2026-12-28T09:00:00Z");
    private static final Instant EXPIRY = START.plusSeconds(3600);

    private final ParkingSession session = activeSession();
    private final ParkingExtension extension =
            new ParkingExtension(session, 30, new BigDecimal("20.00"), EXPIRY.minusSeconds(60));

    private static ParkingSession activeSession() {
        ParkingZone zone = new ParkingZone("C", "Zona C", new BigDecimal("40.00"), 480, true);
        ParkingSession session = new ParkingSession(null, null, zone, "PARK-1", 60, new BigDecimal("40.00"), START);
        session.recordPayment("SUCCESS", START);
        return session;
    }

    @Test
    void successAddsTimeToOldExpiryOnlyOnce() {
        assertThat(extension.recordPayment("SUCCESS", "GT-1", EXPIRY.minusSeconds(10))).isTrue();
        assertThat(extension.recordPayment("SUCCESS", "GT-1", EXPIRY.minusSeconds(5))).isFalse();

        assertThat(session.getExpiresAt()).isEqualTo(EXPIRY.plusSeconds(1800));
        assertThat(extension.getStatus()).isEqualTo(ParkingExtensionStatus.APPLIED);
        assertThat(extension.getPreviousExpiresAt()).isEqualTo(EXPIRY);
        assertThat(extension.getNewExpiresAt()).isEqualTo(EXPIRY.plusSeconds(1800));
    }

    @Test
    void failedPaymentDoesNotChangeSession() {
        extension.recordPayment("FAILED", null, EXPIRY.minusSeconds(10));

        assertThat(extension.getStatus()).isEqualTo(ParkingExtensionStatus.PAYMENT_FAILED);
        assertThat(session.getExpiresAt()).isEqualTo(EXPIRY);
        assertThat(session.getStatus()).isEqualTo(ParkingSessionStatus.ACTIVE);
    }

    @Test
    void confirmationAfterExpiryReactivatesSessionFromOldExpiry() {
        session.expireIfPast(EXPIRY);
        extension.recordPayment("SUCCESS", "GT-1", EXPIRY.plusSeconds(300));

        assertThat(session.getStatus()).isEqualTo(ParkingSessionStatus.ACTIVE);
        assertThat(session.getExpiresAt()).isEqualTo(EXPIRY.plusSeconds(1800));
    }

    @Test
    void confirmationAfterNewExpiryRequiresRefund() {
        session.expireIfPast(EXPIRY);
        extension.recordPayment("SUCCESS", "GT-1", EXPIRY.plusSeconds(1800));

        assertThat(extension.getStatus()).isEqualTo(ParkingExtensionStatus.REFUND_REQUIRED);
        assertThat(extension.getGlobalTransactionId()).isEqualTo("GT-1");
        assertThat(session.getStatus()).isEqualTo(ParkingSessionStatus.EXPIRED);
        assertThat(session.getExpiresAt()).isEqualTo(EXPIRY);
    }

    @Test
    void acceptsOnlyMatchingPayment() {
        assertThat(extension.matchesPayment(null, new BigDecimal("20.0"), "RSD")).isTrue();
        assertThat(extension.matchesPayment(null, new BigDecimal("1.00"), "RSD")).isFalse();
        assertThat(extension.matchesPayment(null, new BigDecimal("20.00"), "EUR")).isFalse();
    }
}
