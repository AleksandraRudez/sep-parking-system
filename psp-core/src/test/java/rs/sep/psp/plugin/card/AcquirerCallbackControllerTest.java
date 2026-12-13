package rs.sep.psp.plugin.card;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import rs.sep.psp.common.HmacSigner;
import rs.sep.psp.payment.PaymentService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AcquirerCallbackControllerTest {

    @Test
    void acceptsSignedQrOutcomeAndRoutesItToTheQrPlugin() throws Exception {
        Instant now = Instant.parse("2026-12-05T12:00:00Z");
        String timestamp = String.valueOf(now.getEpochSecond());
        String body = """
                {"paymentId":"BANK-1","merchantId":"ACQ-1001","stan":"765432",
                 "method":"QR","status":"SUCCESS","globalTransactionId":"GT-1"}
                """;
        HmacSigner signer = new HmacSigner("test-hmac-secret");
        PaymentService payments = mock(PaymentService.class);
        AcquirerCallbackController controller = new AcquirerCallbackController(payments,
                new AcquirerProperties("http://bank", "test-hmac-secret", "PSP-SEP"),
                new ObjectMapper().findAndRegisterModules(), Clock.fixed(now, ZoneOffset.UTC));

        var response = controller.callback(body, timestamp, signer.sign(timestamp, body));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(payments).complete(eq("QR"), eq("BANK-1"), eq("765432"), eq("ACQ-1001"),
                argThat(outcome -> outcome.status().name().equals("SUCCESS")
                        && "GT-1".equals(outcome.globalTransactionId())));
    }
}
