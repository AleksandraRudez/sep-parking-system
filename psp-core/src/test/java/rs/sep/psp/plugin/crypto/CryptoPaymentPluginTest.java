package rs.sep.psp.plugin.crypto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import rs.sep.psp.merchant.Merchant;
import rs.sep.psp.payment.PaymentProperties;
import rs.sep.psp.payment.PaymentTransaction;
import rs.sep.psp.payment.TransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CryptoPaymentPluginTest {

    private static final Instant NOW = Instant.parse("2027-01-02T12:00:00Z");

    private final CryptoPaymentRepository payments = mock(CryptoPaymentRepository.class);
    private final EthereumClient ethereum = mock(EthereumClient.class);
    private final EthRateService rates = mock(EthRateService.class);
    private final Merchant merchant = mock(Merchant.class);
    private final CryptoPaymentPlugin plugin = new CryptoPaymentPlugin(payments, ethereum, rates,
            new PaymentProperties("http://psp", Set.of("RSD"), Duration.ofMinutes(15), Duration.ofMinutes(15)),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(merchant.getCryptoWalletAddress()).thenReturn("0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        when(rates.rate("RSD")).thenReturn(new BigDecimal("170000"));
        when(ethereum.latestBlockNumber()).thenReturn(100L);
        when(payments.findById(any())).thenReturn(Optional.empty());
    }

    private PaymentTransaction transaction(Instant expiresAt) {
        return new PaymentTransaction(merchant, "PARK-1", NOW, new BigDecimal("40.00"), "RSD", expiresAt);
    }

    @Test
    void amountAlreadyTakenIsReplacedWithAnother() {
        when(payments.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uq_crypto_wallet_amount"))
                .thenAnswer(inv -> inv.getArgument(0));
        PaymentTransaction tx = transaction(NOW.plusSeconds(900));

        assertThat(plugin.start(tx).redirectUrl()).isEqualTo("http://psp/checkout/crypto/" + tx.getId());

        ArgumentCaptor<CryptoPayment> saved = ArgumentCaptor.forClass(CryptoPayment.class);
        verify(payments, times(2)).saveAndFlush(saved.capture());
        assertThat(saved.getAllValues().get(0).getAmountWei())
                .isNotEqualTo(saved.getAllValues().get(1).getAmountWei());
    }

    @Test
    void withoutRatePaymentDoesNotStart() {
        when(rates.rate("RSD")).thenThrow(new IllegalStateException("Kurs ETH nije dostupan"));
        assertThatThrownBy(() -> plugin.start(transaction(NOW.plusSeconds(900))))
                .isInstanceOf(IllegalStateException.class);
        verify(payments, never()).saveAndFlush(any());
    }

    @Test
    void startInterruptedByCrashIsClosedOnlyAfterDeadline() {
        assertThat(plugin.checkStatus(transaction(NOW.plusSeconds(1)))).isEmpty();
        assertThat(plugin.checkStatus(transaction(NOW.minusSeconds(1)))).get()
                .extracting(o -> o.status()).isEqualTo(TransactionStatus.ERROR);
    }
}
