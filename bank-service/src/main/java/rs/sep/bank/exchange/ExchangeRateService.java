package rs.sep.bank.exchange;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Konverzija iznosa po kursu banke (kada se valuta placanja razlikuje od valute racuna, i za IPS QR u RSD).
 *
 * <p>Kurs se preuzima sa kursne liste NBS i cuva u memoriji {@code refreshInterval}. Ako API nije dostupan,
 * koristi se poslednji preuzeti kurs, a ako ga nema, kurs iz {@code bank.exchange-rates}. Podrzane valute su
 * one iz {@code bank.exchange-rates}, bez obzira na to sta API vraca.
 */
@Service
public class ExchangeRateService {

    private static final Logger log = LoggerFactory.getLogger(ExchangeRateService.class);
    /** Posle neuspelog preuzimanja ne pokusava se ponovo pri svakom placanju, nego tek posle ovog vremena. */
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofMinutes(1);

    private final Map<String, BigDecimal> configuredRates;
    private final LiveRateSource liveSource;
    private final Duration refreshInterval;
    private final Clock clock;

    private volatile Snapshot snapshot;

    /** Samo kurs iz konfiguracije, bez preuzimanja sa interneta. */
    public ExchangeRateService(BankProperties props) {
        this(props.exchangeRates(), null, Duration.ofHours(1), Clock.systemUTC());
    }

    @Autowired
    public ExchangeRateService(BankProperties props, ExchangeApiProperties api, NbsRateClient nbs, Clock clock) {
        this(props.exchangeRates(), api.enabled() ? nbs : null, api.refreshInterval(), clock);
    }

    ExchangeRateService(Map<String, BigDecimal> configuredRates, LiveRateSource liveSource, Duration refreshInterval,
                        Clock clock) {
        this.configuredRates = Map.copyOf(configuredRates);
        this.liveSource = liveSource;
        this.refreshInterval = refreshInterval;
        this.clock = clock;
    }

    public boolean supports(String currency) {
        return configuredRates.containsKey(currency);
    }

    public BigDecimal convert(BigDecimal amount, String from, String to) {
        if (from.equals(to)) {
            return amount;
        }
        BigDecimal inRsd = amount.multiply(rateToRsd(from));
        return inRsd.divide(rateToRsd(to), 2, RoundingMode.HALF_UP);
    }

    /** Vrednost jedne jedinice valute u RSD po trenutnom kursu banke. */
    public BigDecimal rateToRsd(String currency) {
        if (!supports(currency)) {
            throw new BankException(HttpStatus.BAD_REQUEST, "Valuta " + currency + " nije podrzana");
        }
        if ("RSD".equals(currency)) {
            return BigDecimal.ONE;
        }
        BigDecimal live = liveRates().get(currency);
        return live != null ? live : configuredRates.get(currency);
    }

    private Map<String, BigDecimal> liveRates() {
        if (liveSource == null) {
            return Map.of();
        }
        Snapshot current = snapshot;
        if (current != null && current.isFresh(clock.instant())) {
            return current.rates();
        }
        synchronized (this) {
            current = snapshot;
            Instant now = clock.instant();
            if (current != null && current.isFresh(now)) {
                return current.rates();
            }
            try {
                Map<String, BigDecimal> rates = Map.copyOf(liveSource.fetchRatesToRsd());
                snapshot = new Snapshot(rates, now.plus(refreshInterval));
                log.info("Preuzet kurs NBS: EUR={}, USD={}", rates.get("EUR"), rates.get("USD"));
                return rates;
            } catch (RuntimeException e) {
                Map<String, BigDecimal> previous = current == null ? Map.of() : current.rates();
                snapshot = new Snapshot(previous, now.plus(RETRY_AFTER_FAILURE));
                log.warn("Kursna lista nije dostupna ({}); koristi se {}", e.getMessage(),
                        previous.isEmpty() ? "kurs iz podesavanja" : "poslednji preuzeti kurs");
                return previous;
            }
        }
    }

    private record Snapshot(Map<String, BigDecimal> rates, Instant validUntil) {

        boolean isFresh(Instant now) {
            return now.isBefore(validUntil);
        }
    }
}
