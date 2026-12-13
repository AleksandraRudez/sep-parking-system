package rs.sep.psp.plugin.qr;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import rs.sep.psp.merchant.Merchant;
import rs.sep.psp.payment.PaymentTransaction;
import rs.sep.psp.payment.TransactionStatus;
import rs.sep.psp.plugin.PaymentStart;
import rs.sep.psp.plugin.card.AcquirerClient;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class QrPaymentPluginTest {

    private final AcquirerClient acquirer = mock(AcquirerClient.class);
    private final QrPaymentPlugin plugin = new QrPaymentPlugin(acquirer);
    private final PaymentTransaction transaction = mock(PaymentTransaction.class);
    private final Merchant merchant = mock(Merchant.class);
    private final Instant timestamp = Instant.parse("2026-12-05T12:00:00Z");

    @BeforeEach
    void setUp() {
        when(transaction.getMerchant()).thenReturn(merchant);
        when(merchant.getAcquirerMerchantId()).thenReturn("ACQ-1001");
        when(transaction.getAmount()).thenReturn(new BigDecimal("25.00"));
        when(transaction.getCurrency()).thenReturn("EUR");
        when(transaction.getStan()).thenReturn("765432");
        when(transaction.getPspTimestamp()).thenReturn(timestamp);
        when(transaction.getExpiresAt()).thenReturn(timestamp.plusSeconds(900));
    }

    @Test
    void startsQrPaymentAtTheBankAndMapsTheFinalStatus() {
        when(acquirer.createQrPayment("ACQ-1001", new BigDecimal("25.00"), "EUR", "765432", timestamp, timestamp.plusSeconds(900)))
                .thenReturn(new AcquirerClient.CreatePaymentResponse("BANK-1", "http://bank/pay/qr/BANK-1"));

        PaymentStart start = plugin.start(transaction);

        assertThat(plugin.code()).isEqualTo("QR");
        assertThat(start).isEqualTo(new PaymentStart("BANK-1", "http://bank/pay/qr/BANK-1"));
        verify(acquirer).createQrPayment("ACQ-1001", new BigDecimal("25.00"), "EUR", "765432", timestamp, timestamp.plusSeconds(900));
    }

    @Test
    void queriesTheBankWhenTheCallbackHasNotArrived() {
        when(acquirer.status("ACQ-1001", "765432", timestamp))
                .thenReturn(new AcquirerClient.StatusResponse("BANK-1", "SUCCESS", "GT-1", timestamp));

        assertThat(plugin.checkStatus(transaction))
                .contains(new rs.sep.psp.plugin.PaymentOutcome(TransactionStatus.SUCCESS, "GT-1", timestamp));
    }
}
