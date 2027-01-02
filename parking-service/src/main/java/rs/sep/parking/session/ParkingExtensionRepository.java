package rs.sep.parking.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParkingExtensionRepository extends JpaRepository<ParkingExtension, UUID> {

    List<ParkingExtension> findAllBySessionIdInOrderByCreatedAt(Collection<UUID> sessionIds);

    Optional<ParkingExtension> findBySessionIdAndStatus(UUID sessionId, ParkingExtensionStatus status);

    long countBySessionIdAndStatus(UUID sessionId, ParkingExtensionStatus status);

    boolean existsBySessionVehicleIdAndStatus(UUID vehicleId, ParkingExtensionStatus status);

    @EntityGraph(attributePaths = {"session", "session.vehicle", "session.zone"})
    Optional<ParkingExtension> findByMerchantOrderIdAndSessionAccountEmail(String merchantOrderId, String email);

    @Query("select e.session.id from ParkingExtension e where e.merchantOrderId = :orderId")
    Optional<UUID> findSessionIdByOrderId(@Param("orderId") String orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ParkingExtension e where e.merchantOrderId = :orderId")
    Optional<ParkingExtension> findByMerchantOrderIdForUpdate(@Param("orderId") String orderId);

    @Query("""
            select e.merchantOrderId from ParkingExtension e
             where e.status = rs.sep.parking.session.ParkingExtensionStatus.WAITING_FOR_PAYMENT
               and e.createdAt < :before
            """)
    List<String> findWaitingOrderIdsCreatedBefore(@Param("before") Instant before);
}
