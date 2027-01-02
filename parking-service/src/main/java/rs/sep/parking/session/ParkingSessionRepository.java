package rs.sep.parking.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ParkingSessionRepository extends JpaRepository<ParkingSession, UUID> {

    @EntityGraph(attributePaths = {"vehicle", "zone"})
    List<ParkingSession> findAllByAccountEmailOrderByCreatedAtDesc(String email);

    /** Istorija parking sesija korisnika, stranicu po stranicu (najnovije prve). */
    @EntityGraph(attributePaths = {"vehicle", "zone"})
    Page<ParkingSession> findByAccountEmailOrderByCreatedAtDesc(String email, Pageable pageable);

    /**
     * Nalozi koji i dalje cekaju ishod placanja, a napravljeni su pre zadatog trenutka. Ukljuceni su i oni za koje
     * parking nije dobio odgovor na inicijalizaciju, jer PSP mozda ipak ima transakciju.
     */
    @Query("""
            select s.merchantOrderId from ParkingSession s
             where s.status = rs.sep.parking.session.ParkingSessionStatus.WAITING_FOR_PAYMENT
               and s.createdAt < :before
            """)
    List<String> findWaitingOrderIdsCreatedBefore(@Param("before") Instant before);

    Optional<ParkingSession> findByIdAndAccountEmail(UUID id, String email);

    Optional<ParkingSession> findByMerchantOrderId(String merchantOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ParkingSession s where s.merchantOrderId = :orderId")
    Optional<ParkingSession> findByMerchantOrderIdForUpdate(@Param("orderId") String orderId);

    @EntityGraph(attributePaths = {"vehicle", "zone"})
    Optional<ParkingSession> findWithDetailsByIdAndAccountEmail(UUID id, String email);

    @Query("select s.vehicle.id from ParkingSession s where s.id = :id and s.account.email = :email")
    Optional<UUID> findVehicleId(@Param("id") UUID id, @Param("email") String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ParkingSession s where s.id = :id")
    Optional<ParkingSession> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Istekle sesije oznacava jednim UPDATE-om sa uslovom, a ne citanjem pa upisom celog reda: tako ne moze da
     * pregazi produzenje koje je upravo pomerilo expires_at.
     */
    @Modifying
    @Query("""
            update ParkingSession s set s.status = rs.sep.parking.session.ParkingSessionStatus.EXPIRED
             where s.status = rs.sep.parking.session.ParkingSessionStatus.ACTIVE and s.expiresAt <= :now
               and s.account.id = (select a.id from ParkingAccount a where a.email = :email)
            """)
    int expirePast(@Param("email") String email, @Param("now") Instant now);

    boolean existsByVehicleIdAndStatusIn(UUID vehicleId, Collection<ParkingSessionStatus> statuses);
}
