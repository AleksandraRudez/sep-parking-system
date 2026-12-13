package rs.sep.parking.session;

import rs.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class ParkingPricing {

    private static final int MIN_DURATION_MINUTES = 15;
    /** Parking se kupuje u koracima od 15 minuta; proverava se na serveru, ne samo u browseru. */
    public static final int DURATION_STEP_MINUTES = 15;
    /** Valuta u kojoj parking naplacuje. */
    public static final String CURRENCY = "RSD";

    private ParkingPricing() {
    }

    public static BigDecimal calculate(ParkingZone zone, int durationMinutes) {
        if (durationMinutes < MIN_DURATION_MINUTES || durationMinutes > zone.getMaxDurationMinutes()) {
            throw new IllegalArgumentException("Trajanje mora biti između " + MIN_DURATION_MINUTES + " i "
                    + zone.getMaxDurationMinutes() + " minuta za izabranu zonu.");
        }
        if (durationMinutes % DURATION_STEP_MINUTES != 0) {
            throw new IllegalArgumentException("Trajanje mora biti u koracima od " + DURATION_STEP_MINUTES
                    + " minuta (15, 30, 45, ...).");
        }
        return zone.getHourlyRate()
                .multiply(BigDecimal.valueOf(durationMinutes))
                .divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }
}
