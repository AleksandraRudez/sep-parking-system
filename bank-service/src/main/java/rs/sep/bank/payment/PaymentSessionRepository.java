package rs.sep.bank.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentSessionRepository extends JpaRepository<PaymentSession, UUID> {

    @Query("select s from PaymentSession s join fetch s.merchant where s.id = :id")
    Optional<PaymentSession> findWithMerchant(UUID id);

    /** Zakljucava placanje dok se odlucuje o ishodu, da ga obrada i oporavak ne bi zavrsili razlicito. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from PaymentSession s where s.id = :id")
    Optional<PaymentSession> findByIdForUpdate(UUID id);

    @Query("""
            select s from PaymentSession s
              join fetch s.merchant m
              join fetch m.account
             where s.id = :id
            """)
    Optional<PaymentSession> findWithMerchantAndAccount(UUID id);

    @Query("""
            select s from PaymentSession s
              join fetch s.merchant m
              join fetch m.account
             where s.qrReference = :qrReference
            """)
    Optional<PaymentSession> findWithMerchantAndAccountByQrReference(String qrReference);

    @Query("""
            select s from PaymentSession s join fetch s.merchant m
             where m.merchantId = :merchantId and s.stan = :stan and s.pspTimestamp = :pspTimestamp
            """)
    Optional<PaymentSession> findByTrace(String merchantId, String stan, Instant pspTimestamp);

    /** Forme koje niko nije iskoristio dok su vazile; banka ih sama zatvara i javlja PSP-u. */
    @Query("""
            select s.id from PaymentSession s
             where s.status = rs.sep.bank.payment.PaymentSessionStatus.CREATED and s.expiresAt <= :now
            """)
    List<UUID> findExpiredIds(Instant now);

    /**
     * Prebacuje formu u EXPIRED samo ako je i dalje neiskoriscena i istekla, pa se istek ne moze
     * preklopiti sa placanjem koje je kupac zapoceo u istom trenutku.
     *
     * @return 1 ako je forma upravo zatvorena, 0 ako ju je u medjuvremenu neko iskoristio
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentSession s set s.status = rs.sep.bank.payment.PaymentSessionStatus.EXPIRED, s.updatedAt = :now
             where s.id = :id and s.status = rs.sep.bank.payment.PaymentSessionStatus.CREATED and s.expiresAt <= :now
            """)
    int expireIfUnused(UUID id, Instant now);

    /** Placanja cija je obrada zapoceta, a ishod nije upisan (npr. banka je pala usred obrade). */
    @Query("""
            select s.id from PaymentSession s
             where s.status = rs.sep.bank.payment.PaymentSessionStatus.PROCESSING and s.updatedAt < :before
            """)
    List<UUID> findStuckIds(Instant before);

    /**
     * Zauzima formu za jedan pokusaj placanja. Uspeva samo jednom, i to samo dok forma vazi,
     * pa ni dvostruki klik ni ponovno slanje forme ne mogu da naplate dvaput.
     *
     * @return 1 ako je forma zauzeta, 0 ako je istekla ili vec iskoriscena
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentSession s set s.status = rs.sep.bank.payment.PaymentSessionStatus.PROCESSING, s.updatedAt = :now
             where s.id = :id and s.status = rs.sep.bank.payment.PaymentSessionStatus.CREATED and s.expiresAt > :now
            """)
    int claim(UUID id, Instant now);
}
