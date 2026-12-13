package rs.sep.bank.card;

import org.junit.jupiter.api.Test;
import rs.sep.bank.account.Account;
import rs.sep.bank.payment.CardForm;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;

import static org.assertj.core.api.Assertions.assertThat;

class CardLockoutTest {

    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");

    private Card card() {
        return new Card("hmac", "4242", CardBrand.VISA, "Petar Petrovic", YearMonth.of(2029, 12), "cvv",
                new Account("1", "Petar", "RSD", BigDecimal.TEN));
    }

    @Test
    void cardIsBlockedAfterThreeWrongAttemptsAndUnblocksLater() {
        Card card = card();

        assertThat(card.registerFailedAttempt(NOW)).isFalse();
        assertThat(card.registerFailedAttempt(NOW)).isFalse();
        assertThat(card.registerFailedAttempt(NOW)).isTrue();

        assertThat(card.isBlocked(NOW.plusSeconds(60))).isTrue();
        assertThat(card.isBlocked(NOW.plus(Card.BLOCK_DURATION))).isFalse();
    }

    @Test
    void correctEntryResetsCounter() {
        Card card = card();
        card.registerFailedAttempt(NOW);
        card.registerFailedAttempt(NOW);

        card.resetFailedAttempts();

        assertThat(card.registerFailedAttempt(NOW)).isFalse();
        assertThat(card.isBlocked(NOW)).isFalse();
    }

    @Test
    void cardFormNeverPrintsPanOrCvv() {
        String text = new CardForm("4242 4242 4242 4242", "Petar", "12/29", "123").toString();

        assertThat(text).doesNotContain("4242 4242").doesNotContain("424242424242").doesNotContain("123")
                .contains("****4242");
    }
}
