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
import jakarta.persistence.UniqueConstraint;
import rs.sep.parking.account.ParkingAccount;
import rs.sep.parking.vehicle.ParkingVehicle;
import rs.sep.parking.zone.ParkingZone;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parking_sessions", uniqueConstraints = {
        @UniqueConstraint(name = "uq_parking_session_order", columnNames = "merchant_order_id")
})
public class ParkingSession {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private ParkingAccount account;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private ParkingVehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "zone_code", nullable = false)
    private ParkingZone zone;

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

    /** Valuta naplate; cuva se uz iznos i poredi sa potvrdom PSP-a. */
    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ParkingSessionStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    /** ID transakcije koji je dodelio servis za placanje (banka), dobijen od PSP-a. */
    @Column(name = "global_transaction_id", length = 100)
    private String globalTransactionId;

    protected ParkingSession() {
    }

    public ParkingSession(ParkingAccount account, ParkingVehicle vehicle, ParkingZone zone, String merchantOrderId,
                          int durationMinutes, BigDecimal amount, Instant createdAt) {
        this.account = account;
        this.vehicle = vehicle;
        this.zone = zone;
        this.merchantOrderId = merchantOrderId;
        this.durationMinutes = durationMinutes;
        this.amount = amount;
        this.currency = ParkingPricing.CURRENCY;
        this.createdAt = createdAt;
        this.status = ParkingSessionStatus.WAITING_FOR_PAYMENT;
    }

    /** Da li se transakcija PSP-a odnosi bas na ovaj nalog: isti iznos, valuta i PSP paymentId. */
    public boolean matchesPayment(String paymentId, BigDecimal paidAmount, String paidCurrency) {
        return paidAmount != null && amount.compareTo(paidAmount) == 0
                && currency.equals(paidCurrency)
                && (pspPaymentId == null || pspPaymentId.toString().equals(paymentId));
    }

    public void paymentInitialized(UUID pspPaymentId, String paymentUrl) {
        this.pspPaymentId = pspPaymentId;
        this.paymentUrl = paymentUrl;
    }

    public boolean recordPayment(String paymentStatus, Instant now) {
        return recordPayment(paymentStatus, null, now);
    }

    public boolean recordPayment(String paymentStatus, String globalTransactionId, Instant now) {
        if (status != ParkingSessionStatus.WAITING_FOR_PAYMENT) {
            return false;
        }
        switch (paymentStatus) {
            case "SUCCESS" -> {
                this.globalTransactionId = globalTransactionId;
                status = ParkingSessionStatus.ACTIVE;
                startedAt = now;
                expiresAt = now.plusSeconds(durationMinutes * 60L);
            }
            case "FAILED", "ERROR", "EXPIRED" -> status = ParkingSessionStatus.PAYMENT_FAILED;
            case "CREATED", "PENDING" -> {
                return false;
            }
            default -> throw new IllegalArgumentException("Nepoznat status PSP transakcije: " + paymentStatus);
        }
        return true;
    }

    /** PSP ne zna za ovaj nalog, dakle placanje nije ni pokrenuto; nalog se zatvara da vozilo ne ostane zauzeto. */
    public void abandon() {
        if (status == ParkingSessionStatus.WAITING_FOR_PAYMENT && pspPaymentId == null) {
            status = ParkingSessionStatus.PAYMENT_FAILED;
        }
    }

    /**
     * Dodaje placeno vreme na dosadasnji istek. Sesija koja je istekla dok se produzenje placalo ponovo
     * postaje aktivna.
     *
     * @return false ako bi i novi istek vec prosao, pa sesija nije menjana
     */
    boolean extend(int minutes, Instant now) {
        if (status != ParkingSessionStatus.ACTIVE && status != ParkingSessionStatus.EXPIRED) {
            return false;
        }
        Instant extended = expiresAt.plusSeconds(minutes * 60L);
        if (!extended.isAfter(now)) {
            return false;
        }
        expiresAt = extended;
        status = ParkingSessionStatus.ACTIVE;
        return true;
    }

    public void expireIfPast(Instant now) {
        if (status == ParkingSessionStatus.ACTIVE && expiresAt != null && !expiresAt.isAfter(now)) {
            status = ParkingSessionStatus.EXPIRED;
        }
    }

    public UUID getId() { return id; }
    public ParkingAccount getAccount() { return account; }
    public ParkingVehicle getVehicle() { return vehicle; }
    public ParkingZone getZone() { return zone; }
    public String getMerchantOrderId() { return merchantOrderId; }
    public UUID getPspPaymentId() { return pspPaymentId; }
    public String getPaymentUrl() { return paymentUrl; }
    public int getDurationMinutes() { return durationMinutes; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public ParkingSessionStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public String getGlobalTransactionId() { return globalTransactionId; }
}
