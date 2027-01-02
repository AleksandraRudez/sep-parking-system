package rs.sep.bank.payment;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Specijalni slucaj 8 (konkurentno placanje sa istog i na isti racun) i oporavak prekinutih placanja, nad pravim
 * PostgreSQL-om, jer mock repozitorijumi ne mogu da pokazu da zakljucavanje zaista radi. Bez Docker-a se preskace.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "DB_USERNAME=ignored", "DB_PASSWORD=ignored",
        "bank.card-hmac-key=test-kljuc-za-hmac-kartica-0123456789",
        "bank.psp.hmac-secret=test-tajna-psp-banka-0123456789",
        "bank.exchange-api.enabled=false"})
class ConcurrentPaymentTest {

    private static final String ANA = "265-0000000000002-98";
    private static final String MARKO = "265-0000000000003-95";
    private static final String PARKING = "265-0000000001001-11";
    private static final CardForm ANA_CARD = new CardForm("5555555555554444", "Ana Anic", "06/28", "456");
    private static final CardForm MARKO_CARD = new CardForm("4000056655665556", "Marko Markovic", "03/30", "789");
    private static final AtomicInteger STAN = new AtomicInteger();

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired PaymentSessionService payments;
    @Autowired QrPaymentService qrPayments;
    @Autowired PaymentSessionRepository sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @MockitoBean PspNotifier notifier;

    @BeforeEach
    void resetBalances() {
        jdbc.update("update bank_account set reserved_balance = 0");
        setBalance(ANA, "500.00");
        setBalance(MARKO, "20000.00");
        setBalance(PARKING, "0.00");
    }

    @Test
    void parallelCardPaymentsNeverSpendMoreThanTheBalance() throws Exception {
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            PaymentSession form = newForm("100.00", "CARD", 600);
            attempts.add(() -> paidByCard(form, ANA_CARD));
        }

        assertThat(successes(attempts)).isEqualTo(5);
        assertThat(balance(ANA, "available_balance")).isEqualByComparingTo("0.00");
        assertThat(balance(ANA, "reserved_balance")).isEqualByComparingTo("500.00");
    }

    @Test
    void cardAndQrPaymentsShareTheSameBalance() throws Exception {
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            PaymentSession form = newForm("1000.00", "CARD", 600);
            PaymentSession qr = newForm("1000.00", "QR", 600);
            attempts.add(() -> paidByCard(form, MARKO_CARD));
            attempts.add(() -> paidByQr(qr, MARKO));
        }

        assertThat(successes(attempts)).isEqualTo(20);
        assertThat(balance(MARKO, "available_balance")).isEqualByComparingTo("0.00");
        // Karticom je novac rezervisan, a QR kodom prebacen prodavcu: zbir mora biti tacno 20 x 1000
        assertThat(balance(MARKO, "reserved_balance").add(balance(PARKING, "available_balance")))
                .isEqualByComparingTo("20000.00");
    }

    @Test
    void parallelQrPaymentsToTheSameMerchantAreAllCredited() throws Exception {
        setBalance(ANA, "20000.00");
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            PaymentSession qr = newForm("37.50", "QR", 600);
            String payer = i % 2 == 0 ? ANA : MARKO;
            attempts.add(() -> paidByQr(qr, payer));
        }

        assertThat(successes(attempts)).isEqualTo(40);
        assertThat(balance(PARKING, "available_balance")).isEqualByComparingTo("1500.00");
        assertThat(balance(ANA, "available_balance").add(balance(MARKO, "available_balance")))
                .isEqualByComparingTo("38500.00");
    }

    @Test
    void sameFormSubmittedInParallelIsChargedOnce() throws Exception {
        PaymentSession form = newForm("100.00", "CARD", 600);
        List<Callable<Boolean>> attempts = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            attempts.add(() -> paidByCard(form, ANA_CARD));
        }

        assertThat(successes(attempts)).isEqualTo(1);
        assertThat(balance(ANA, "reserved_balance")).isEqualByComparingTo("100.00");
    }

    @Test
    void expiryCheckDoesNotOverwritePaymentInProgress() throws Exception {
        PaymentSession qr = newForm("100.00", "QR", 2);
        CountDownLatch claimed = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(1)) {
            // Placanje je zauzelo nalog pre isteka, a transakcija se zavrsava tek posle isteka
            Future<?> payment = pool.submit(() -> tx.executeWithoutResult(status -> {
                assertThat(sessions.claim(qr.getId(), Instant.now())).isEqualTo(1);
                claimed.countDown();
                sleep(3500);
            }));
            claimed.await();
            sleep(2200);
            assertThat(payment.isDone()).isFalse();

            assertThat(qrPayments.status(qr.getId()).status()).isEqualTo("PROCESSING");
            payment.get(10, TimeUnit.SECONDS);
        }
        assertThat(status(qr)).isEqualTo(PaymentSessionStatus.PROCESSING);
    }

    @Test
    void interruptedPaymentIsClosedWithoutChargeAndReported() {
        PaymentSession form = newForm("100.00", "CARD", 600);
        interruptProcessing(form);

        payments.recoverStuck(Duration.ofSeconds(60));

        assertThat(status(form)).isEqualTo(PaymentSessionStatus.ERROR);
        assertThat(balance(ANA, "reserved_balance")).isEqualByComparingTo("0.00");
        // Obavestenje se pravi van transakcije, pa prodavac vec mora biti ucitan
        verify(notifier).notifyOutcome(argThat(s -> s.getId().equals(form.getId())
                && s.getMerchant().getMerchantId().equals("ACQ-1001")), eq("CARD"));
        assertThat(payments.pay(form.getId(), ANA_CARD)).isInstanceOf(PaymentResult.Unavailable.class);
    }

    @Test
    void recoveryDoesNotTouchRecentOrFinishedPayments() {
        PaymentSession recent = newForm("100.00", "CARD", 600);
        tx.executeWithoutResult(status -> sessions.claim(recent.getId(), Instant.now()));
        PaymentSession paid = newForm("100.00", "CARD", 600);
        assertThat(paidByCard(paid, ANA_CARD)).isTrue();
        jdbc.update("update payment_session set updated_at = now() - interval '5 minutes' where id = ?", paid.getId());

        payments.recoverStuck(Duration.ofSeconds(60));

        assertThat(status(recent)).isEqualTo(PaymentSessionStatus.PROCESSING);
        assertThat(status(paid)).isEqualTo(PaymentSessionStatus.SUCCESS);
        verify(notifier, never()).notifyOutcome(any(), any());
    }

    private void interruptProcessing(PaymentSession form) {
        tx.executeWithoutResult(status -> sessions.claim(form.getId(), Instant.now()));
        jdbc.update("update payment_session set updated_at = now() - interval '5 minutes' where id = ?", form.getId());
    }

    private PaymentSession newForm(String amount, String method, int validSeconds) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return payments.create("PSP-SEP", "ACQ-1001", new BigDecimal(amount), "RSD",
                String.format("%06d", STAN.incrementAndGet()), now, now.plusSeconds(validSeconds), method);
    }

    private boolean paidByCard(PaymentSession form, CardForm card) {
        return payments.pay(form.getId(), card) instanceof PaymentResult.Processed p
                && p.status() == PaymentSessionStatus.SUCCESS;
    }

    private boolean paidByQr(PaymentSession qr, String payerAccount) {
        var account = jdbc.queryForMap("select id, mobile_user_id from bank_account where account_number = ?",
                payerAccount);
        String payload = qrPayments.page(qr.getId()).orElseThrow().payload();
        return qrPayments.pay(payload, (Long) account.get("mobile_user_id"), (Long) account.get("id"))
                .status().equals("SUCCESS");
    }

    /** Pusta sve pokusaje u istom trenutku i broji uspesne. Izuzetak u bilo kom pokusaju obara test. */
    private static long successes(List<Callable<Boolean>> attempts) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(attempts.size())) {
            List<Future<Boolean>> results = attempts.stream().map(attempt -> pool.submit(() -> {
                start.await();
                return attempt.call();
            })).toList();
            start.countDown();
            long count = 0;
            for (Future<Boolean> result : results) {
                if (result.get(30, TimeUnit.SECONDS)) {
                    count++;
                }
            }
            return count;
        }
    }

    private PaymentSessionStatus status(PaymentSession session) {
        return sessions.findById(session.getId()).orElseThrow().getStatus();
    }

    private void setBalance(String account, String amount) {
        jdbc.update("update bank_account set available_balance = ? where account_number = ?",
                new BigDecimal(amount), account);
    }

    private BigDecimal balance(String account, String column) {
        return jdbc.queryForObject("select " + column + " from bank_account where account_number = ?",
                BigDecimal.class, account);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
