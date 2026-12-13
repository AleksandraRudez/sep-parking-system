package rs.sep.bank.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import rs.sep.bank.account.Account;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.exchange.ExchangeRateService;
import rs.sep.bank.merchant.AcquirerMerchant;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class QrPaymentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");

    private final PaymentSessionRepository sessions = mock(PaymentSessionRepository.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final PspNotifier notifier = mock(PspNotifier.class);
    private final Account recipient = mock(Account.class);
    private final Account payer = mock(Account.class);
    private final BankProperties properties = new BankProperties("http://bank", Duration.ofMinutes(15), "key",
            "http://mobile", new BankProperties.Psp("PSP-SEP", "hmac", "http://psp/callback",
            "http://psp/checkout/return/card", "http://psp/checkout/return/qr"),
            Map.of("RSD", BigDecimal.ONE, "EUR", new BigDecimal("117.20")));
    private final ExchangeRateService exchange = new ExchangeRateService(properties);
    private final IpsQrCodeService qrCodes = new IpsQrCodeService(exchange);
    private final PaymentSession session = new PaymentSession(
            new AcquirerMerchant("ACQ-1001", "Parking", recipient, "PSP-SEP"),
            new BigDecimal("250.00"), "RSD", "000001", NOW, NOW, NOW.plusSeconds(900));
    private QrPaymentService service;
    private String payload;

    @BeforeEach
    void setUp() {
        session.lockExchangeRate(BigDecimal.ONE);
        when(recipient.getId()).thenReturn(99L);
        when(recipient.getAccountNumber()).thenReturn("265-0000000001001-11");
        when(recipient.getOwnerName()).thenReturn("Parking Servis d.o.o.");
        when(recipient.getCurrency()).thenReturn("RSD");
        when(payer.getId()).thenReturn(42L);
        when(payer.getCurrency()).thenReturn("RSD");
        when(accounts.findByIdAndMobileUserId(42L, 7L)).thenReturn(Optional.of(payer));
        when(sessions.findWithMerchantAndAccountByQrReference(session.getQrReference()))
                .thenReturn(Optional.of(session));
        when(sessions.findById(session.getId())).thenReturn(Optional.of(session));
        payload = qrCodes.create(session).payload();
        service = new QrPaymentService(sessions, accounts, exchange, qrCodes, notifier, properties,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void confirmsAndNotifiesOnlyAfterTheAtomicTransferSucceeds() {
        when(sessions.claim(session.getId(), NOW)).thenReturn(1);
        when(accounts.findById(42L)).thenReturn(Optional.of(payer));
        when(accounts.debit(42L, new BigDecimal("250.00"))).thenReturn(1);
        when(accounts.credit(99L, new BigDecimal("250.00"))).thenReturn(1);

        QrPaymentService.QrPaymentResponse result = service.pay(payload, 7L, 42L);

        assertThat(result.status()).isEqualTo("SUCCESS");
        assertThat(session.getStatus()).isEqualTo(PaymentSessionStatus.SUCCESS);
        verify(accounts).credit(99L, new BigDecimal("250.00"));
        verify(notifier).notifyOutcome(session, "QR");
    }

    @Test
    void insufficientFundsDeclinesWithoutCreditingTheMerchant() {
        when(sessions.claim(session.getId(), NOW)).thenReturn(1);
        when(accounts.findById(42L)).thenReturn(Optional.of(payer));
        when(accounts.debit(42L, new BigDecimal("250.00"))).thenReturn(0);

        QrPaymentService.QrPaymentResponse result = service.pay(payload, 7L, 42L);

        assertThat(result.status()).isEqualTo("FAILED");
        assertThat(session.getStatus()).isEqualTo(PaymentSessionStatus.FAILED);
        verify(accounts, never()).credit(any(), any());
        verify(notifier).notifyOutcome(session, "QR");
    }

    @Test
    void alreadyClaimedQrCannotDebitTheBuyerAgain() {
        when(sessions.claim(session.getId(), NOW)).thenReturn(0);

        assertThatThrownBy(() -> service.pay(payload, 7L, 42L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("vec iskoriscen");

        verify(accounts, never()).debit(any(), any());
        verify(notifier, never()).notifyOutcome(any(), any());
    }

    @Test
    void changedAmountInPayloadCannotChangeLockedQrAmount() {
        String tamperedPayload = payload.replace("RSD250,00", "RSD100,00");

        assertThatThrownBy(() -> service.pay(tamperedPayload, 7L, 42L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("ne odgovaraju");

        verify(sessions, never()).claim(any(), any());
        verify(accounts, never()).debit(any(), any());
        verify(accounts, never()).credit(any(), any());
        verify(notifier, never()).notifyOutcome(any(), any());
    }

    @Test
    void qrCannotBePaidFromForeignCurrencyAccount() {
        Account eur = mock(Account.class);
        when(eur.getId()).thenReturn(43L);
        when(eur.getCurrency()).thenReturn("EUR");
        when(accounts.findByIdAndMobileUserId(43L, 7L)).thenReturn(Optional.of(eur));

        assertThatThrownBy(() -> service.pay(payload, 7L, 43L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("dinarskog");

        verify(sessions, never()).claim(any(), any());
    }

    @Test
    void qrCannotBePaidFromSomeoneElsesAccount() {
        when(accounts.findByIdAndMobileUserId(42L, 8L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.pay(payload, 8L, 42L))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("ne pripada");

        verify(sessions, never()).claim(any(), any());
    }
}
