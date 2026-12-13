package rs.sep.psp.plugin.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import rs.sep.psp.common.HmacSigner;
import rs.sep.psp.payment.PaymentService;
import rs.sep.psp.plugin.PaymentOutcome;
import rs.sep.psp.plugin.qr.QrPaymentPlugin;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;

/** Banka asinhrono javlja ishod placanja (korak 6 u specifikaciji). */
@RestController
@RequestMapping("/api/acquirer")
public class AcquirerCallbackController {

    private static final Logger log = LoggerFactory.getLogger(AcquirerCallbackController.class);

    private final PaymentService paymentService;
    private final HmacSigner signer;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AcquirerCallbackController(PaymentService paymentService, AcquirerProperties props,
                                      ObjectMapper objectMapper, Clock clock) {
        this.paymentService = paymentService;
        this.signer = new HmacSigner(props.hmacSecret());
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @PostMapping("/callback")
    public ResponseEntity<Void> callback(@RequestBody String body,
                                         @RequestHeader(value = HmacSigner.TIMESTAMP_HEADER, required = false) String timestamp,
                                         @RequestHeader(value = HmacSigner.SIGNATURE_HEADER, required = false) String signature)
            throws IOException {
        if (!signer.verify(timestamp, body, signature, clock.instant())) {
            log.warn("Odbijen callback banke sa neispravnim potpisom");
            return ResponseEntity.status(401).build();
        }
        Callback callback = objectMapper.readValue(body, Callback.class);
        // Bez ovih polja PSP ne moze da proveri da se obavestenje odnosi bas na njegovu transakciju
        if (isBlank(callback.paymentId()) || isBlank(callback.stan()) || isBlank(callback.merchantId())
                || callback.status() == null) {
            return ResponseEntity.badRequest().build();
        }
        String method = callback.method() == null ? CardPaymentPlugin.CODE
                : callback.method().toUpperCase(Locale.ROOT);
        if (!method.equals(CardPaymentPlugin.CODE) && !method.equals(QrPaymentPlugin.CODE)) {
            return ResponseEntity.badRequest().build();
        }
        var outcome = CardPaymentPlugin.toOutcome(callback.status());
        if (outcome.isEmpty()) {
            return ResponseEntity.badRequest().build();
        }
        paymentService.complete(method, callback.paymentId(), callback.stan(), callback.merchantId(),
                new PaymentOutcome(outcome.get(), callback.globalTransactionId(), callback.acquirerTimestamp()));
        return ResponseEntity.ok().build();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    record Callback(String paymentId, String merchantId, String stan, String method, String status,
                    String globalTransactionId, Instant acquirerTimestamp) {
    }
}
