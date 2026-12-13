package rs.sep.parking.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import rs.sep.parking.config.ParkingProperties;
import rs.sep.parking.session.ParkingSessionService;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;

@RestController
public class PspWebhookController {

    private static final Logger log = LoggerFactory.getLogger(PspWebhookController.class);

    private final ParkingSessionService sessions;
    private final ObjectMapper objectMapper;
    private final HmacSigner signer;
    private final Clock clock;

    public PspWebhookController(ParkingSessionService sessions, ObjectMapper objectMapper,
                               ParkingProperties properties, Clock clock) throws NoSuchAlgorithmException {
        this.sessions = sessions;
        this.objectMapper = objectMapper;
        this.clock = clock;
        byte[] apiKeyHash = MessageDigest.getInstance("SHA-256")
                .digest(properties.psp().apiKey().getBytes(StandardCharsets.UTF_8));
        this.signer = new HmacSigner(HexFormat.of().formatHex(apiKeyHash));
    }

    @PostMapping("/api/psp/webhook")
    public ResponseEntity<Void> webhook(@RequestBody String body,
                                        @RequestHeader(value = "X-Timestamp", required = false) String timestamp,
                                        @RequestHeader(value = "X-Signature", required = false) String signature) {
        if (!signer.verify(timestamp, body, signature, clock.instant())) {
            log.warn("Odbijena je PSP webhook poruka sa neispravnim potpisom ili timestamp-om.");
            return ResponseEntity.status(401).build();
        }

        PspClient.PaymentStatus payment;
        try {
            payment = objectMapper.readValue(body, PspClient.PaymentStatus.class);
        } catch (JsonProcessingException e) {
            log.warn("Odbijena je neispravna PSP webhook poruka.");
            return ResponseEntity.badRequest().build();
        }
        if (payment.merchantOrderId() == null || payment.status() == null) {
            return ResponseEntity.badRequest().build();
        }
        if (!java.util.Set.of("CREATED", "PENDING", "SUCCESS", "FAILED", "ERROR", "EXPIRED")
                .contains(payment.status())) {
            return ResponseEntity.badRequest().build();
        }
        try {
            sessions.recordPaymentStatus(payment.merchantOrderId(), payment.status(), payment.globalTransactionId());
        } catch (IllegalArgumentException e) {
            log.warn("PSP webhook se odnosi na nepoznat parking nalog: {}", payment.merchantOrderId());
            return ResponseEntity.notFound().build();
        }
        log.info("PSP status {} zabeležen za parking nalog {}", payment.status(), payment.merchantOrderId());
        return ResponseEntity.ok().build();
    }
}
