package rs.sep.parking.zone;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;

@Component
public class ParkingZoneSeeder implements ApplicationRunner {

    private final ParkingZoneRepository zones;

    public ParkingZoneSeeder(ParkingZoneRepository zones) {
        this.zones = zones;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (zones.count() != 0) {
            return;
        }
        // Iste vrednosti pravila upisuje i migracija V4 za zone koje su vec bile u bazi
        LocalTime from = LocalTime.of(7, 0);
        LocalTime to = LocalTime.of(21, 0);
        zones.saveAll(List.of(
                new ParkingZone("A", "Zona A - centar", new BigDecimal("80.00"), 120, true,
                        false, 0, 120, from, to),
                new ParkingZone("B", "Zona B - šira zona", new BigDecimal("60.00"), 240, true,
                        true, 2, 360, from, to),
                new ParkingZone("C", "Zona C - periferija", new BigDecimal("40.00"), 480, true,
                        true, 3, 720, null, null)
        ));
    }
}
