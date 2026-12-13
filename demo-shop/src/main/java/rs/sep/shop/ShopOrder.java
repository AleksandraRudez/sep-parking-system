package rs.sep.shop;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/** Narudzbina u test prodavnici. Status menja samo potvrda od PSP-a (webhook ili provera statusa), ne redirect kupca. */
public class ShopOrder {

    private static final Set<String> FINAL = Set.of("SUCCESS", "FAILED", "ERROR", "EXPIRED", "GRESKA");

    private final String orderId;
    private final String description;
    private final BigDecimal amount;
    private final String currency;
    private final Instant createdAt;
    private volatile String paymentId;
    private volatile String status = "NOVA";
    private volatile String globalTransactionId;

    public ShopOrder(String orderId, String description, BigDecimal amount, String currency) {
        this.orderId = orderId;
        this.description = description;
        this.amount = amount;
        this.currency = currency;
        this.createdAt = Instant.now();
    }

    public synchronized void paymentStarted(String paymentId) {
        this.paymentId = paymentId;
        this.status = "CEKA_PLACANJE";
    }

    /** Konacan ishod se upisuje samo jednom; kasnija (ili ponovljena) poruka ne moze da ga promeni. */
    public synchronized boolean confirmed(String status, String globalTransactionId) {
        if (isFinal()) {
            return false;
        }
        this.status = status;
        this.globalTransactionId = globalTransactionId;
        return true;
    }

    /**
     * Potvrda PSP-a mora da se odnosi bas na ovu narudzbinu: isti PSP paymentId, isti iznos i ista valuta.
     * Tako ni ispravno potpisana poruka za neku drugu (npr. jeftiniju) transakciju ne moze da potvrdi ovu.
     */
    public boolean matches(String pspPaymentId, BigDecimal pspAmount, String pspCurrency) {
        return pspAmount != null && amount.compareTo(pspAmount) == 0
                && currency.equals(pspCurrency)
                && (paymentId == null || paymentId.equals(pspPaymentId));
    }

    public boolean isFinal() {
        return FINAL.contains(status);
    }

    public String getOrderId() { return orderId; }
    public String getDescription() { return description; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Instant getCreatedAt() { return createdAt; }
    public String getPaymentId() { return paymentId; }
    public String getStatus() { return status; }
    public String getGlobalTransactionId() { return globalTransactionId; }
}
