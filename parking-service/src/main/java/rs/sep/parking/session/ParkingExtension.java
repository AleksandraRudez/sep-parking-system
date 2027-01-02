package rs.sep.parking.session;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Jedno produzenje parking sesije: nova kupovina sa svojim nalogom i svojom PSP transakcijom. */
@Entity
@Table(name = "parking_extensions")
public class ParkingExtension {

    /** Po ovom prefiksu se nalog produzenja razlikuje od naloga pocetne kupovine. */
    public static final String ORDER_PREFIX = "PARK-EXT-";

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "session_id", nullable = false)
    private ParkingSession session;

    @Column(name = "merchant_order_id", nullable = false, unique = true, length = 64)
    private String merchantOrderId;

    @Column(name = "psp_payment_id")
    private UUID pspPaymentId;

    @Column(name = "payment_url", length = 1000)
    private String paymentUrl;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ParkingExtensionStatus status;

    @Column(name = "global_transaction_id", length = 100)
    private String globalTransactionId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "previous_expires_at", nullable = false)
    private Instant previousExpiresAt;

    @Column(name = "new_expires_at")
    private Instant newExpiresAt;

    protected ParkingExtension() {
    }

    public ParkingExtension(ParkingSession session, int durationMinutes, BigDecimal amount, Instant now) {
        this.session = session;
        this.merchantOrderId = ORDER_PREFIX + UUID.randomUUID();
        this.durationMinutes = durationMinutes;
        this.amount = amount;
        this.currency = ParkingPricing.CURRENCY;
        this.status = ParkingExtensionStatus.WAITING_FOR_PAYMENT;
        this.createdAt = now;
        this.previousExpiresAt = session.getExpiresAt();
    }

    public static boolean isExtensionOrder(String merchantOrderId) {
        return merchantOrderId != null && merchantOrderId.startsWith(ORDER_PREFIX);
    }

    public boolean isWaiting() {
        return status == ParkingExtensionStatus.WAITING_FOR_PAYMENT;
    }

    public void paymentInitialized(UUID pspPaymentId, String paymentUrl) {
        this.pspPaymentId = pspPaymentId;
        this.paymentUrl = paymentUrl;
    }

    /** Da li se transakcija PSP-a odnosi bas na ovo produzenje: isti iznos, valuta i PSP paymentId. */
    public boolean matchesPayment(String paymentId, BigDecimal paidAmount, String paidCurrency) {
        return paidAmount != null && amount.compareTo(paidAmount) == 0
                && currency.equals(paidCurrency)
                && (pspPaymentId == null || pspPaymentId.toString().equals(paymentId));
    }

    /**
     * Upisuje ishod placanja. Sesija se menja samo kod SUCCESS; neuspeh ne dira vec placeno vreme.
     * Ponovljen ishod se ignorise, pa se vreme ne moze dodati dva puta.
     *
     * @return true ako je status produzenja promenjen
     */
    public boolean recordPayment(String paymentStatus, String globalTransactionId, Instant now) {
        if (!isWaiting()) {
            return false;
        }
        switch (paymentStatus) {
            case "SUCCESS" -> {
                this.globalTransactionId = globalTransactionId;
                if (session.extend(durationMinutes, now)) {
                    status = ParkingExtensionStatus.APPLIED;
                    newExpiresAt = session.getExpiresAt();
                } else {
                    status = ParkingExtensionStatus.REFUND_REQUIRED;
                }
            }
            case "FAILED", "ERROR", "EXPIRED" -> status = ParkingExtensionStatus.PAYMENT_FAILED;
            case "CREATED", "PENDING" -> {
                return false;
            }
            default -> throw new IllegalArgumentException("Nepoznat status PSP transakcije: " + paymentStatus);
        }
        completedAt = now;
        return true;
    }

    /** Placanje nikada nije ni pokrenuto kod PSP-a (npr. PSP nije radio), pa se nalog zatvara. */
    public void abandon(Instant now) {
        if (isWaiting() && pspPaymentId == null) {
            status = ParkingExtensionStatus.PAYMENT_FAILED;
            completedAt = now;
        }
    }

    public UUID getId() { return id; }
    public ParkingSession getSession() { return session; }
    public String getMerchantOrderId() { return merchantOrderId; }
    public UUID getPspPaymentId() { return pspPaymentId; }
    public String getPaymentUrl() { return paymentUrl; }
    public int getDurationMinutes() { return durationMinutes; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public ParkingExtensionStatus getStatus() { return status; }
    public String getGlobalTransactionId() { return globalTransactionId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getPreviousExpiresAt() { return previousExpiresAt; }
    public Instant getNewExpiresAt() { return newExpiresAt; }
}
