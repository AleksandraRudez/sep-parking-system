package rs.sep.psp.payment;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import rs.sep.psp.common.MerchantKeyVault;
import rs.sep.psp.merchant.Merchant;
import rs.sep.psp.merchant.MerchantUrls;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WebhookNotifierTest {

    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");

    private final PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
    private final WebhookProperties props = new WebhookProperties(3, Duration.ofSeconds(10), Duration.ofMinutes(30));
    private MockRestServiceServer server;
    private WebhookNotifier notifier;
    private PaymentTransaction t;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        MerchantKeyVault vault = new MerchantKeyVault("test-master-key-0123456789abcdef0123");
        notifier = new WebhookNotifier(transactions, builder, new ObjectMapper().registerModule(new JavaTimeModule()),
                props, Clock.fixed(NOW, ZoneOffset.UTC), vault);
        Merchant merchant = new Merchant("MRC-1", "Parking", "p@test.rs", "kc-1", "hash", vault.encrypt("webhook-key"),
                new MerchantUrls("https://shop/success", "https://shop/failed", "https://shop/error",
                        "https://shop/hook"));
        t = new PaymentTransaction(merchant, "ORDER-1", NOW, new BigDecimal("100.00"), "RSD", NOW.plusSeconds(900));
        t.startPayment("CARD", "000001", NOW);
        t.complete(TransactionStatus.SUCCESS, "GT-1", NOW);
        when(transactions.claimWebhook(eq(t.getId()), eq(NOW), any())).thenReturn(1);
        when(transactions.findWithMerchant(t.getId())).thenReturn(Optional.of(t));
    }

    @Test
    void successfulDeliveryIsMarkedSent() {
        server.expect(requestTo("https://shop/hook")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Signature", org.hamcrest.Matchers.notNullValue()))
                .andRespond(withSuccess());

        assertThat(notifier.deliver(t.getId())).isTrue();

        verify(transactions).recordWebhookAttempt(t.getId(), WebhookStatus.SENT, 1, null, null);
        server.verify();
    }

    @Test
    void failedDeliveryIsRetriedLater() {
        server.expect(requestTo("https://shop/hook")).andRespond(withServerError());

        assertThat(notifier.deliver(t.getId())).isFalse();

        verify(transactions).recordWebhookAttempt(eq(t.getId()), eq(WebhookStatus.PENDING), eq(1),
                eq(NOW.plusSeconds(10)), any());
    }

    @Test
    void lastFailedAttemptMarksDeliveryFailed() {
        // Vec su potrosena 2 od 3 pokusaja
        t = spy(t);
        doReturn(2).when(t).getWebhookAttempts();
        when(transactions.findWithMerchant(t.getId())).thenReturn(Optional.of(t));
        server.expect(requestTo("https://shop/hook")).andRespond(withServerError());

        assertThat(notifier.deliver(t.getId())).isFalse();

        verify(transactions).recordWebhookAttempt(eq(t.getId()), eq(WebhookStatus.FAILED), eq(3), eq(null), any());
    }

    @Test
    void deliveryAlreadyClaimedElsewhereIsSkipped() {
        when(transactions.claimWebhook(eq(t.getId()), eq(NOW), any())).thenReturn(0);

        assertThat(notifier.deliver(t.getId())).isFalse();

        verify(transactions, never()).recordWebhookAttempt(any(), any(), anyInt(), any(), any());
    }

    @Test
    void retryDelayDoublesUpToTheLimit() {
        assertThat(props.delayAfter(1)).isEqualTo(Duration.ofSeconds(10));
        assertThat(props.delayAfter(2)).isEqualTo(Duration.ofSeconds(20));
        assertThat(props.delayAfter(4)).isEqualTo(Duration.ofSeconds(80));
        assertThat(props.delayAfter(30)).isEqualTo(Duration.ofMinutes(30));
    }
}
