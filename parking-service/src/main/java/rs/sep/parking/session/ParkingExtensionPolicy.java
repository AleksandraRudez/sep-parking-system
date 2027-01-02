package rs.sep.parking.session;

import rs.sep.parking.zone.ParkingZone;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/** Pravila produzenja: da li aktivna sesija sme da se produzi i za najvise koliko minuta. */
public final class ParkingExtensionPolicy {

    private ParkingExtensionPolicy() {
    }

    /**
     * @param usedExtensions broj dosadasnjih uspesnih produzenja ove sesije
     * @param timeZone       vremenska zona u kojoj vazi radno vreme naplate
     */
    public static ExtensionCheck check(ParkingSession session, int usedExtensions, Instant now, ZoneId timeZone) {
        // Status u bazi moze da kasni (ACTIVE i posle isteka), zato se proverava i samo vreme isteka
        if (session.getStatus() != ParkingSessionStatus.ACTIVE || !session.getExpiresAt().isAfter(now)) {
            return ExtensionCheck.denied("Samo aktivna parking sesija može da se produži.");
        }
        ParkingZone zone = session.getZone();
        if (!zone.isActive() || !zone.isExtensionAllowed()) {
            return ExtensionCheck.denied("U ovoj zoni produženje parkinga nije dozvoljeno.");
        }
        if (usedExtensions >= zone.getMaxExtensions()) {
            return ExtensionCheck.denied("Iskorišćen je maksimalan broj produženja za ovu zonu.");
        }

        long purchased = Duration.between(session.getStartedAt(), session.getExpiresAt()).toMinutes();
        long untilMaxTotal = roundDownToStep(zone.getMaxTotalMinutes() - purchased);
        if (untilMaxTotal <= 0) {
            return ExtensionCheck.denied("Dostignuto je maksimalno ukupno trajanje parkiranja u ovoj zoni.");
        }
        long untilClosing = roundDownToStep(minutesUntilChargingEnds(zone, session.getExpiresAt(), timeZone));
        if (untilClosing <= 0) {
            return ExtensionCheck.denied("Produženje bi izašlo iz radnog vremena naplate u ovoj zoni.");
        }
        // Jedno produzenje je jedna kupovina, pa ni ono ne sme biti duze od najduze pojedinacne kupovine
        long max = Math.min(roundDownToStep(zone.getMaxDurationMinutes()), Math.min(untilMaxTotal, untilClosing));
        return ExtensionCheck.upTo((int) max);
    }

    /** Minuti od sadasnjeg isteka sesije do kraja naplate tog dana; 0 ako je istek van radnog vremena. */
    private static long minutesUntilChargingEnds(ParkingZone zone, Instant expiresAt, ZoneId timeZone) {
        if (zone.getChargingTo() == null) {
            return Long.MAX_VALUE;
        }
        ZonedDateTime expiry = expiresAt.atZone(timeZone);
        LocalTime expiryTime = expiry.toLocalTime();
        if (expiryTime.isBefore(zone.getChargingFrom()) || !expiryTime.isBefore(zone.getChargingTo())) {
            return 0;
        }
        ZonedDateTime closing = expiry.toLocalDate().atTime(zone.getChargingTo()).atZone(timeZone);
        return Duration.between(expiry, closing).toMinutes();
    }

    private static long roundDownToStep(long minutes) {
        return minutes - Math.floorMod(minutes, (long) ParkingPricing.DURATION_STEP_MINUTES);
    }
}
