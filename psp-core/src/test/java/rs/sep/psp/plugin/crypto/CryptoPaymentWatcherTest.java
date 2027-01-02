package rs.sep.psp.plugin.crypto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import rs.sep.psp.payment.PaymentService;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CryptoPaymentWatcherTest {

    private static final Instant EXPIRES = Instant.parse("2027-01-02T12:15:00Z");
    private static final String WALLET = "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final BigInteger AMOUNT = new BigInteger("235000012345678");

    private final CryptoPaymentRepository payments = mock(CryptoPaymentRepository.class);
    private final EthereumClient ethereum = mock(EthereumClient.class);
    private final CryptoPaymentWatcher watcher = new CryptoPaymentWatcher(payments, ethereum,
            mock(PaymentService.class), new CryptoProperties(List.of("http://node"), 11155111, "Sepolia", 3,
            Duration.ofMinutes(2), "http://rate", Duration.ofMinutes(5), "http://explorer"));
    private final CryptoPayment payment = new CryptoPayment(UUID.randomUUID(), WALLET, AMOUNT,
            new BigDecimal("170000"), 101, EXPIRES, EXPIRES.minusSeconds(900));

    @BeforeEach
    void setUp() {
        when(payments.findByStatus(CryptoPaymentStatus.WAITING)).thenReturn(List.of(payment));
        when(payments.findById(any())).thenReturn(Optional.empty());
        when(ethereum.latestBlockNumber()).thenReturn(103L);
        when(ethereum.succeeded(any())).thenReturn(true);
    }

    private void block101(Instant time, String to, BigInteger value) {
        when(ethereum.block(101)).thenReturn(Optional.of(new EthereumClient.Block(101, time,
                List.of(new EthereumClient.Transfer("0xhash", "0xkupac", to, value)))));
    }

    private void verifyNotConfirmed() {
        verify(payments, never()).confirm(any(), any(), any(), anyLong(), any());
    }

    @Test
    void exactAmountToTheWalletConfirmsPayment() {
        block101(EXPIRES, WALLET.toUpperCase().replace("0X", "0x"), AMOUNT);
        watcher.scan();
        verify(payments).confirm(payment.getId(), "0xhash", "0xkupac", 101, EXPIRES);
    }

    @Test
    void blockWithoutEnoughConfirmationsIsNotRead() {
        when(ethereum.latestBlockNumber()).thenReturn(102L);
        watcher.scan();
        verify(ethereum, never()).block(anyLong());
    }

    @Test
    void differentAmountOrRecipientIsIgnored() {
        block101(EXPIRES, WALLET, AMOUNT.subtract(BigInteger.ONE));
        watcher.scan();
        block101(EXPIRES, "0xbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", AMOUNT);
        watcher.scan();
        verifyNotConfirmed();
    }

    @Test
    void failedTransactionOnChainDoesNotPay() {
        block101(EXPIRES, WALLET, AMOUNT);
        when(ethereum.succeeded("0xhash")).thenReturn(false);
        watcher.scan();
        verifyNotConfirmed();
        verify(payments).advance(List.of(payment.getId()), 102);
    }

    @Test
    void expiryFollowsBlockTimeWithGracePeriod() {
        block101(EXPIRES.plusSeconds(119), WALLET, BigInteger.ONE);
        watcher.scan();
        verify(payments, never()).expire(any());

        block101(EXPIRES.plusSeconds(121), WALLET, AMOUNT);
        watcher.scan();
        verify(payments).expire(payment.getId());
        verifyNotConfirmed();
    }

    @Test
    void unavailableNetworkNeverExpiresPayment() {
        when(ethereum.latestBlockNumber()).thenThrow(new IllegalStateException("mreza nije dostupna"));
        assertThatThrownBy(watcher::scan).isInstanceOf(IllegalStateException.class);
        verify(payments, never()).expire(any());
        verify(payments, never()).advance(any(), anyLong());
    }

    @Test
    void amountIsRoundedUpAndCarriesTheTag() {
        // 40 / 170000 = 0.000235294117..., na 10 decimala navise 0.0002352942
        assertThat(CryptoPaymentPlugin.amountWei(new BigDecimal("40.00"), new BigDecimal("170000"), 7))
                .isEqualTo(new BigInteger("235294200000007"));
    }
}
