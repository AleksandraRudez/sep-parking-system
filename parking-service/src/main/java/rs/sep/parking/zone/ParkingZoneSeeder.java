package rs.sep.parking.zone;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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
        zones.saveAll(List.of(
                new ParkingZone("A", "Zona A - centar", new BigDecimal("80.00"), 120, true),
                new ParkingZone("B", "Zona B - šira zona", new BigDecimal("60.00"), 240, true),
                new ParkingZone("C", "Zona C - periferija", new BigDecimal("40.00"), 480, true)
        ));
    }
}
