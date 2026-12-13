package rs.sep.parking.vehicle;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParkingVehicleRepository extends JpaRepository<ParkingVehicle, UUID> {

    List<ParkingVehicle> findAllByAccountEmailOrderByCreatedAtDesc(String email);

    Optional<ParkingVehicle> findByIdAndAccountEmail(UUID id, String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select v from ParkingVehicle v where v.id = :id and v.account.email = :email")
    Optional<ParkingVehicle> findByIdAndAccountEmailForUpdate(@Param("id") UUID id, @Param("email") String email);

    boolean existsByAccountIdAndLicensePlate(UUID accountId, String licensePlate);

    Optional<ParkingVehicle> findByAccountIdAndLicensePlate(UUID accountId, String licensePlate);
}
