package rs.sep.parking.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParkingSessionRepository extends JpaRepository<ParkingSession, UUID> {

    @EntityGraph(attributePaths = {"vehicle", "zone"})
    List<ParkingSession> findAllByAccountEmailOrderByCreatedAtDesc(String email);

    Optional<ParkingSession> findByIdAndAccountEmail(UUID id, String email);

    Optional<ParkingSession> findByMerchantOrderId(String merchantOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ParkingSession s where s.merchantOrderId = :orderId")
    Optional<ParkingSession> findByMerchantOrderIdForUpdate(@Param("orderId") String orderId);

    List<ParkingSession> findAllByVehicleIdAndStatus(UUID vehicleId, ParkingSessionStatus status);

    boolean existsByVehicleIdAndStatusIn(UUID vehicleId, Collection<ParkingSessionStatus> statuses);
}
