package rs.sep.parking.zone;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParkingZoneRepository extends JpaRepository<ParkingZone, String> {

    List<ParkingZone> findAllByActiveTrueOrderByCode();

    Optional<ParkingZone> findByCodeAndActiveTrue(String code);
}
