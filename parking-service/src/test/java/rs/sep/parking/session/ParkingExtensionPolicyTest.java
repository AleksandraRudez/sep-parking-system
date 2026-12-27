package rs.sep.parking.session;

import org.junit.jupiter.api.Test;
import rs.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class ParkingExtensionPolicyTest {

    private static final ZoneId BELGRADE = ZoneId.of("Europe/Belgrade");
    /** 10:00 po beogradskom vremenu. */
    private static final Instant START = Instant.parse("2026-12-28T09:00:00Z");
    private static final Instant NOW = START.plusSeconds(60);

    /** Najvise 240 min odjednom, 360 ukupno, 2 produzenja. */
    private static ParkingZone zone(boolean allowed, LocalTime from, LocalTime to) {
        return new ParkingZone("B", "Zona B", new BigDecimal("60.00"), 240, true, allowed, 2, 360, from, to);
    }

    private static ParkingSession activeSession(ParkingZone zone, int minutes) {
        ParkingSession session = new ParkingSession(null, null, zone, "PARK-1", minutes, BigDecimal.TEN, START);
        session.recordPayment("SUCCESS", START);
        return session;
    }

    private static ExtensionCheck check(ParkingZone zone, int minutes, int used) {
        return ParkingExtensionPolicy.check(activeSession(zone, minutes), used, NOW, BELGRADE);
    }

    private static void assertDenied(ExtensionCheck check, String reasonPart) {
        assertThat(check.allowed()).isFalse();
        assertThat(check.maxMinutes()).isZero();
        assertThat(check.reason()).contains(reasonPart);
    }

    @Test
    void allowsUpToRemainingTotalTime() {
        assertThat(check(zone(true, null, null), 180, 1)).isEqualTo(new ExtensionCheck(true, 180, null));
    }

    @Test
    void singleExtensionIsLimitedToMaxDuration() {
        assertThat(check(zone(true, null, null), 60, 0).maxMinutes()).isEqualTo(240);
    }

    @Test
    void deniesUnpaidSession() {
        ParkingSession unpaid = new ParkingSession(null, null, zone(true, null, null), "PARK-1", 60,
                BigDecimal.TEN, START);
        assertDenied(ParkingExtensionPolicy.check(unpaid, 0, NOW, BELGRADE), "aktivna");
    }

    @Test
    void deniesAtTheMomentOfExpiryEvenIfStatusIsStillActive() {
        ParkingSession session = activeSession(zone(true, null, null), 60);
        assertDenied(ParkingExtensionPolicy.check(session, 0, session.getExpiresAt(), BELGRADE), "aktivna");
    }

    @Test
    void deniesWhenZoneForbidsExtension() {
        assertDenied(check(zone(false, null, null), 60, 0), "nije dozvoljeno");
    }

    @Test
    void deniesWhenAllExtensionsAreUsed() {
        assertDenied(check(zone(true, null, null), 60, 2), "broj produženja");
    }

    @Test
    void deniesWhenMaxTotalIsReached() {
        assertDenied(check(zone(true, null, null), 360, 0), "ukupno trajanje");
    }

    @Test
    void limitsToEndOfChargingHoursRoundedToStep() {
        // Istek u 11:00, naplata do 12:40: ostaje 100 min, odnosno 90 u koracima od 15
        assertThat(check(zone(true, LocalTime.of(7, 0), LocalTime.of(12, 40)), 60, 0).maxMinutes()).isEqualTo(90);
    }

    @Test
    void deniesWhenSessionEndsAtEndOfChargingHours() {
        assertDenied(check(zone(true, LocalTime.of(7, 0), LocalTime.of(11, 0)), 60, 0), "radnog vremena");
    }
}
