package rs.sep.bank.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import rs.sep.bank.account.Account;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.card.CardRepository;
import rs.sep.bank.card.CardSecrets;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.exchange.ExchangeRateService;
import rs.sep.bank.merchant.AcquirerMerchant;
import rs.sep.bank.merchant.AcquirerMerchantRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PaymentSessionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");

    private final PaymentSessionRepository sessions = mock(PaymentSessionRepository.class);
    private final AcquirerMerchantRepository merchants = mock(AcquirerMerchantRepository.class);
    private final PspNotifier notifier = mock(PspNotifier.class);
    private final BankProperties props = new BankProperties("http://bank", Duration.ofMinutes(10), "key",
            "http://mobile", new BankProperties.Psp("PSP-SEP", "hmac", "http://psp/callback",
            "http://psp/return/card", "http://psp/return/qr"), Map.of("RSD", BigDecimal.ONE));
    private final AcquirerMerchant merchant = new AcquirerMerchant("ACQ-1001", "Parking",
            new Account("1", "Parking", "RSD", BigDecimal.ZERO), "PSP-SEP");
    private PaymentSessionService service;

    @BeforeEach
    void setUp() {
        when(merchants.findByMerchantId("ACQ-1001")).thenReturn(Optional.of(merchant));
        when(sessions.findByTrace(any(), any(), any())).thenReturn(Optional.empty());
        when(sessions.save(any())).thenAnswer(inv -> inv.getArgument(0));
        service = new PaymentSessionService(sessions, merchants, mock(CardRepository.class),
                mock(AccountRepository.class), mock(CardSecrets.class), new ExchangeRateService(props), notifier,
                props, new TransactionTemplate(mock(PlatformTransactionManager.class)),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void formLastsAtMostTenMinutes() {
        PaymentSession s = service.create("PSP-SEP", "ACQ-1001", BigDecimal.TEN, "RSD", "000001", NOW,
                NOW.plus(Duration.ofMinutes(15)), "CARD");

        assertThat(s.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
    }

    @Test
    void formEndsWhenPspTransactionEndsIfThatIsSooner() {
        PaymentSession s = service.create("PSP-SEP", "ACQ-1001", BigDecimal.TEN, "RSD", "000001", NOW,
                NOW.plus(Duration.ofMinutes(4)), "QR");

        assertThat(s.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(4)));
        assertThat(s.getPaymentMethod()).isEqualTo("QR");
    }

    @Test
    void rejectsAlreadyExpiredPspTransaction() {
        assertThatThrownBy(() -> service.create("PSP-SEP", "ACQ-1001", BigDecimal.TEN, "RSD", "000001", NOW,
                NOW.minusSeconds(1), "CARD"))
                .isInstanceOf(BankException.class)
                .hasMessageContaining("istekao");
    }

    @Test
    void rejectsPspThatDoesNotRepresentTheMerchant() {
        assertThatThrownBy(() -> service.create("DRUGI-PSP", "ACQ-1001", BigDecimal.TEN, "RSD", "000001", NOW,
                null, "CARD"))
                .isInstanceOf(BankException.class)
                .hasMessageContaining("ne zastupa");
        verify(sessions, never()).save(any());
    }

    @Test
    void expiredUnusedFormIsClosedAndReportedToPsp() {
        PaymentSession s = new PaymentSession(merchant, BigDecimal.TEN, "RSD", "000001", NOW, NOW.minusSeconds(600),
                NOW.minusSeconds(1), "QR");
        when(sessions.findExpiredIds(NOW)).thenReturn(List.of(s.getId()));
        when(sessions.expireIfUnused(s.getId(), NOW)).thenReturn(1);
        when(sessions.findWithMerchant(s.getId())).thenReturn(Optional.of(s));

        assertThat(service.expireAbandoned()).isEqualTo(1);
        verify(notifier).notifyOutcome(s, "QR");
    }

    @Test
    void formPaidInTheMeantimeIsNotReportedAsExpired() {
        PaymentSession s = new PaymentSession(merchant, BigDecimal.TEN, "RSD", "000001", NOW, NOW.minusSeconds(600),
                NOW.minusSeconds(1));
        when(sessions.findExpiredIds(NOW)).thenReturn(List.of(s.getId()));
        when(sessions.expireIfUnused(s.getId(), NOW)).thenReturn(0);

        assertThat(service.expireAbandoned()).isZero();
        verify(notifier, never()).notifyOutcome(any(), any());
    }
}
