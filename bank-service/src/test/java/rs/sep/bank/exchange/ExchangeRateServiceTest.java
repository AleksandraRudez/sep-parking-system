package rs.sep.bank.exchange;

import org.junit.jupiter.api.Test;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExchangeRateServiceTest {

    private static final Map<String, BigDecimal> CONFIGURED =
            Map.of("RSD", BigDecimal.ONE, "EUR", new BigDecimal("117.20"), "USD", new BigDecimal("108.50"));

    private final ExchangeRateService service = new ExchangeRateService(new BankProperties(null, null, null, null, null,
            CONFIGURED));

    @Test
    void sameCurrencyIsNotConverted() {
        assertThat(service.convert(new BigDecimal("200.00"), "RSD", "RSD")).isEqualByComparingTo("200.00");
    }

    @Test
    void euroIsConvertedToDinars() {
        assertThat(service.convert(new BigDecimal("10.00"), "EUR", "RSD")).isEqualByComparingTo("1172.00");
    }

    @Test
    void crossRateGoesThroughDinars() {
        assertThat(service.convert(new BigDecimal("10.00"), "EUR", "USD")).isEqualByComparingTo("10.80");
    }

    @Test
    void unknownCurrencyIsRejected() {
        assertThatThrownBy(() -> service.convert(BigDecimal.TEN, "JPY", "RSD")).isInstanceOf(BankException.class);
    }

    @Test
    void liveRateIsUsedInsteadOfConfiguredRate() {
        ExchangeRateService live = new ExchangeRateService(CONFIGURED,
                () -> Map.of("EUR", new BigDecimal("117.6471")), Duration.ofHours(1), fixedClock());

        assertThat(live.convert(new BigDecimal("10.00"), "EUR", "RSD")).isEqualByComparingTo("1176.47");
    }

    @Test
    void liveRateIsCachedUntilRefreshInterval() {
        AtomicInteger calls = new AtomicInteger();
        MutableClock clock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
        ExchangeRateService live = new ExchangeRateService(CONFIGURED, () -> {
            calls.incrementAndGet();
            return Map.of("EUR", new BigDecimal("117.60"));
        }, Duration.ofHours(1), clock);

        live.rateToRsd("EUR");
        live.rateToRsd("EUR");
        assertThat(calls).hasValue(1);

        clock.now = clock.now.plus(Duration.ofMinutes(61));
        live.rateToRsd("EUR");
        assertThat(calls).hasValue(2);
    }

    @Test
    void configuredRateIsUsedWhenApiIsUnavailable() {
        ExchangeRateService live = new ExchangeRateService(CONFIGURED, () -> {
            throw new IllegalStateException("timeout");
        }, Duration.ofHours(1), fixedClock());

        assertThat(live.rateToRsd("EUR")).isEqualByComparingTo("117.20");
    }

    @Test
    void lastKnownRateIsKeptWhenApiFailsLater() {
        AtomicInteger calls = new AtomicInteger();
        MutableClock clock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
        ExchangeRateService live = new ExchangeRateService(CONFIGURED, () -> {
            if (calls.incrementAndGet() > 1) {
                throw new IllegalStateException("API nije dostupan");
            }
            return Map.of("EUR", new BigDecimal("117.60"));
        }, Duration.ofHours(1), clock);

        assertThat(live.rateToRsd("EUR")).isEqualByComparingTo("117.60");
        clock.now = clock.now.plus(Duration.ofHours(2));
        assertThat(live.rateToRsd("EUR")).isEqualByComparingTo("117.60");
    }

    @Test
    void currencyMissingFromConfigurationIsRejectedEvenIfApiHasIt() {
        ExchangeRateService live = new ExchangeRateService(CONFIGURED,
                () -> Map.of("JPY", new BigDecimal("0.68")), Duration.ofHours(1), fixedClock());

        assertThatThrownBy(() -> live.rateToRsd("JPY")).isInstanceOf(BankException.class);
    }

    @Test
    void nbsRateIsDividedByParity() {
        Map<String, BigDecimal> rates = NbsRateClient.toRatesPerUnit(List.of(
                new NbsRateClient.Rate("EUR", "2026-12-08", 1, new BigDecimal("117.6471")),
                new NbsRateClient.Rate("JPY", "2026-12-08", 100, new BigDecimal("68.5000")),
                new NbsRateClient.Rate("ATS", "2026-12-08", 1, null)));

        assertThat(rates.get("EUR")).isEqualByComparingTo("117.6471");
        assertThat(rates.get("JPY")).isEqualByComparingTo("0.685");
        assertThat(rates).doesNotContainKey("ATS");
    }

    private static Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);
    }

    private static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
