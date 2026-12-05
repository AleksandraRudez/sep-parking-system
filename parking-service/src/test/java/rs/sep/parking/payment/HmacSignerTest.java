package rs.sep.parking.payment;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HmacSignerTest {

    @Test
    void verifiesSignedFreshWebhookAndRejectsTamperedOrStaleMessages() {
        HmacSigner signer = new HmacSigner("test-secret");
        Instant now = Instant.parse("2026-12-01T10:00:00Z");
        String timestamp = Long.toString(now.getEpochSecond());
        String body = "{\"status\":\"SUCCESS\"}";
        String signature = signer.sign(timestamp, body);

        assertTrue(signer.verify(timestamp, body, signature, now));
        assertFalse(signer.verify(timestamp, body + " ", signature, now));
        assertFalse(signer.verify(timestamp, body, signature, now.plusSeconds(301)));
    }
}
