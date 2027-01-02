package rs.sep.psp.plugin.crypto;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** Status se menja samo iz WAITING i samo jednim UPDATE-om, pa ni dve instance PSP-a ne mogu da se sudare. */
public interface CryptoPaymentRepository extends JpaRepository<CryptoPayment, UUID> {

    List<CryptoPayment> findByStatus(CryptoPaymentStatus status);

    /** @return 1 ako je uplata upisana, 0 ako je placanje vec zavrseno */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CryptoPayment p
               set p.status = rs.sep.psp.plugin.crypto.CryptoPaymentStatus.CONFIRMED, p.txHash = :txHash,
                   p.payerAddress = :payer, p.blockNumber = :blockNumber, p.blockTime = :blockTime
             where p.transactionId = :id and p.status = rs.sep.psp.plugin.crypto.CryptoPaymentStatus.WAITING
            """)
    int confirm(UUID id, String txHash, String payer, long blockNumber, Instant blockTime);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update CryptoPayment p set p.status = rs.sep.psp.plugin.crypto.CryptoPaymentStatus.EXPIRED
             where p.transactionId = :id and p.status = rs.sep.psp.plugin.crypto.CryptoPaymentStatus.WAITING
            """)
    int expire(UUID id);

    /** Blok je pregledan za navedena placanja; sledeci pregled nastavlja od narednog. */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CryptoPayment p set p.nextBlock = :nextBlock where p.transactionId in :ids and p.nextBlock < :nextBlock")
    int advance(Collection<UUID> ids, long nextBlock);
}
