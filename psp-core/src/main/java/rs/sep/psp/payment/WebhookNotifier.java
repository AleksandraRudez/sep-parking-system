package rs.sep.psp.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClient;
import rs.sep.psp.common.HmacSigner;
import rs.sep.psp.common.MerchantKeyVault;
import rs.sep.psp.payment.dto.PaymentStatusResponse;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Obavestava prodavca o ishodu transakcije (POST na njegov webhook URL), po principu outbox-a.
 * <p>
 * Kada transakcija dobije konacan ishod, u istoj transakciji baze se upisuje i webhook_status = PENDING
 * ({@link PaymentTransaction}). Odmah posle upisa ovde se pokusava slanje; ako prodavac ne odgovori 2xx,
 * zakazani posao ponavlja slanje sa sve duzim razmakom (10 s, 20 s, 40 s, ...) do najveceg broja pokusaja.
 * Posle toga status je FAILED, a prodavac i dalje moze sam da proveri status preko GET /api/v1/payments.
 * <p>
 * Telo je potpisano HMAC-om; kljuc je SHA-256 hash API kljuca prodavca (hex), koji prodavac moze sam da izracuna.
 * PSP taj kljuc cuva samo sifrovan ({@link MerchantKeyVault}), pa ga nema ni ko procita bazu.
 */
@Component
public class WebhookNotifier {

    private static final Logger log = LoggerFactory.getLogger(WebhookNotifier.class);
    /** Koliko dugo je slanje "zauzeto"; ako PSP padne usred slanja, posle ovoga ga preuzima zakazani posao. */
    private static final Duration LEASE = Duration.ofSeconds(60);

    private final PaymentTransactionRepository transactions;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final WebhookProperties props;
    private final Clock clock;
    private final MerchantKeyVault vault;

    public WebhookNotifier(PaymentTransactionRepository transactions, RestClient.Builder builder,
                           ObjectMapper objectMapper, WebhookProperties props, Clock clock, MerchantKeyVault vault) {
        this.vault = vault;
        this.transactions = transactions;
        this.restClient = builder.build();
        this.objectMapper = objectMapper;
        this.props = props;
        this.clock = clock;
    }

    /** Prvi pokusaj odmah posle upisa ishoda u bazu. */
    @Async
    @TransactionalEventListener
    public void onPaymentCompleted(PaymentCompletedEvent event) {
        deliver(event.transactionId());
    }

    /** Ponovni pokusaji za obavestenja koja nisu prosla (i za ona koja su ostala posle restarta PSP-a). */
    @Scheduled(fixedDelayString = "${psp.webhook.poll-interval:10s}", initialDelayString = "15s")
    public void deliverDue() {
        for (UUID id : transactions.findDueWebhookIds(clock.instant())) {
            try {
                deliver(id);
            } catch (RuntimeException e) {
                log.error("Slanje obavestenja za transakciju {} nije uspelo", id, e);
            }
        }
    }

    /** @return true ako je prodavac potvrdio prijem */
    boolean deliver(UUID transactionId) {
        Instant now = clock.instant();
        if (transactions.claimWebhook(transactionId, now, now.plus(LEASE)) == 0) {
            return false;
        }
        PaymentTransaction t = transactions.findWithMerchant(transactionId).orElseThrow();
        int attempt = t.getWebhookAttempts() + 1;
        String url = t.getMerchant().getUrls().webhookUrl();
        try {
            send(t, url);
            transactions.recordWebhookAttempt(t.getId(), WebhookStatus.SENT, attempt, null, null);
            log.info("Prodavac obavesten o transakciji {} ({}), pokusaj {}", t.getId(), t.getStatus(), attempt);
            return true;
        } catch (RuntimeException e) {
            String error = truncate(e.getMessage());
            if (attempt >= props.maxAttempts()) {
                transactions.recordWebhookAttempt(t.getId(), WebhookStatus.FAILED, attempt, null, error);
                log.error("Prodavac nije obavesten o transakciji {} posle {} pokusaja: {}", t.getId(), attempt, error);
            } else {
                Instant next = clock.instant().plus(props.delayAfter(attempt));
                transactions.recordWebhookAttempt(t.getId(), WebhookStatus.PENDING, attempt, next, error);
                log.warn("Webhook {} za transakciju {} nije uspeo (pokusaj {}), sledeci u {}: {}", url, t.getId(),
                        attempt, next, error);
            }
            return false;
        }
    }

    private void send(PaymentTransaction t, String url) {
        String body = toJson(PaymentStatusResponse.of(t));
        String webhookKey = t.getMerchant().getWebhookSecretEnc();
        if (webhookKey == null) {
            throw new IllegalStateException("Prodavac nema kljuc za potpis webhook-a");
        }
        HmacSigner signer = new HmacSigner(vault.decrypt(webhookKey));
        String timestamp = String.valueOf(clock.instant().getEpochSecond());
        restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .header(HmacSigner.TIMESTAMP_HEADER, timestamp)
                .header(HmacSigner.SIGNATURE_HEADER, signer.sign(timestamp, body))
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }

    private static String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 300 ? message : message.substring(0, 300);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
