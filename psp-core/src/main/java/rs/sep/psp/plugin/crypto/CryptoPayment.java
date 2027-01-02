package rs.sep.psp.plugin.crypto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.UUID;

/** Kripto deo PSP transakcije: trazeni iznos i novcanik, i transakcija na mrezi kojom je placeno. */
@Entity
@Table(name = "crypto_payment")
public class CryptoPayment implements Persistable<UUID> {

    @Id
    private UUID transactionId;

    @Column(nullable = false)
    private String walletAddress;

    @Column(nullable = false, precision = 38, scale = 0)
    private BigInteger amountWei;

    @Column(nullable = false)
    private BigDecimal rate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CryptoPaymentStatus status;

    @Column(nullable = false)
    private long nextBlock;

    @Column(nullable = false)
    private Instant expiresAt;

    private String txHash;
    private String payerAddress;
    private Long blockNumber;
    private Instant blockTime;

    @Column(nullable = false)
    private Instant createdAt;

    protected CryptoPayment() {
    }

    public CryptoPayment(UUID transactionId, String walletAddress, BigInteger amountWei, BigDecimal rate,
                         long nextBlock, Instant expiresAt, Instant createdAt) {
        this.transactionId = transactionId;
        this.walletAddress = walletAddress;
        this.amountWei = amountWei;
        this.rate = rate;
        this.status = CryptoPaymentStatus.WAITING;
        this.nextBlock = nextBlock;
        this.expiresAt = expiresAt;
        this.createdAt = createdAt;
    }

    /** Iznos u ETH, bez nula na kraju. */
    public String amountEth() {
        return new BigDecimal(amountWei, 18).stripTrailingZeros().toPlainString();
    }

    @Override
    public UUID getId() { return transactionId; }

    /** Red se samo dodaje kroz save, a menja se UPDATE upitima, pa save uvek znaci INSERT. */
    @Override
    public boolean isNew() { return true; }

    public String getWalletAddress() { return walletAddress; }
    public BigInteger getAmountWei() { return amountWei; }
    public BigDecimal getRate() { return rate; }
    public CryptoPaymentStatus getStatus() { return status; }
    public long getNextBlock() { return nextBlock; }
    public Instant getExpiresAt() { return expiresAt; }
    public String getTxHash() { return txHash; }
    public String getPayerAddress() { return payerAddress; }
    public Long getBlockNumber() { return blockNumber; }
    public Instant getBlockTime() { return blockTime; }
}
