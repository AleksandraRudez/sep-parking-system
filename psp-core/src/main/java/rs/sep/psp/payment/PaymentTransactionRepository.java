package rs.sep.psp.payment;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, UUID> {

    Optional<PaymentTransaction> findByMerchantIdAndMerchantOrderId(UUID merchantId, String merchantOrderId);

    Optional<PaymentTransaction> findByIdAndMerchantId(UUID id, UUID merchantId);

    /** GLOBAL_TRANSACTION_ID dodeljuje banka; pretraga je uvek ogranicena na transakcije jednog prodavca. */
    Optional<PaymentTransaction> findByMerchantIdAndGlobalTransactionId(UUID merchantId, String globalTransactionId);

    Optional<PaymentTransaction> findByPaymentMethodAndExternalPaymentId(String paymentMethod, String externalPaymentId);

    /** Zakljucava transakciju da dva istovremena klika na "Plati" ne bi pokrenula placanje dvaput. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PaymentTransaction t join fetch t.merchant where t.id = :id")
    Optional<PaymentTransaction> findByIdForUpdate(UUID id);

    @Query("select t from PaymentTransaction t join fetch t.merchant where t.id = :id")
    Optional<PaymentTransaction> findWithMerchant(UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from PaymentTransaction t where t.paymentMethod = :paymentMethod and t.externalPaymentId = :externalPaymentId")
    Optional<PaymentTransaction> findByExternalIdForUpdate(String paymentMethod, String externalPaymentId);

    /** Transakcije u kojima kupac nije izabrao nacin placanja do isteka roka. */
    @Query("select t.id from PaymentTransaction t where t.status = rs.sep.psp.payment.TransactionStatus.CREATED and t.expiresAt < :now")
    List<UUID> findExpiredCheckoutIds(Instant now);

    /** Placanja koja cekaju ishod duze od zadatog vremena (callback servisa za placanje nije stigao). */
    @Query("select t.id from PaymentTransaction t where t.status = rs.sep.psp.payment.TransactionStatus.PENDING and t.updatedAt < :before")
    List<UUID> findPendingIdsNotUpdatedSince(Instant before);

    /** Obavestenja koja su na redu za slanje (outbox). */
    @Query("""
            select t.id from PaymentTransaction t
             where t.webhookStatus = rs.sep.psp.payment.WebhookStatus.PENDING and t.webhookNextAttemptAt <= :now
             order by t.webhookNextAttemptAt
            """)
    List<UUID> findDueWebhookIds(Instant now);

    /**
     * Zauzima slanje obavestenja: pomera sledeci pokusaj na leaseUntil, pa isto obavestenje ne mogu istovremeno
     * da salju i neposredno slanje i zakazani posao. Ako slanje pukne usred, pokusaj se ponavlja posle leaseUntil.
     *
     * @return 1 ako je slanje zauzeto, 0 ako ga je vec neko drugi zauzeo ili poslao
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentTransaction t set t.webhookNextAttemptAt = :leaseUntil, t.version = t.version + 1
             where t.id = :id and t.webhookStatus = rs.sep.psp.payment.WebhookStatus.PENDING
               and t.webhookNextAttemptAt <= :now
            """)
    int claimWebhook(UUID id, Instant now, Instant leaseUntil);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update PaymentTransaction t
               set t.webhookStatus = :status, t.webhookAttempts = :attempts, t.webhookNextAttemptAt = :nextAttemptAt,
                   t.webhookLastError = :lastError, t.version = t.version + 1
             where t.id = :id
            """)
    int recordWebhookAttempt(UUID id, WebhookStatus status, int attempts, Instant nextAttemptAt, String lastError);

    @Query(value = "select lpad(cast(nextval('stan_seq') as varchar), 6, '0')", nativeQuery = true)
    String nextStan();
}
