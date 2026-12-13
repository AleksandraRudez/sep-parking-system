package rs.sep.bank.exchange;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Izvor kursa u realnom vremenu (kursna lista NBS).
 *
 * @param enabled          false: koristi se samo kurs iz {@code bank.exchange-rates}
 * @param url              adresa API-ja sa danasnjom kursnom listom
 * @param refreshInterval  koliko dugo se preuzet kurs koristi pre ponovnog preuzimanja
 * @param timeout          najduze cekanje na odgovor API-ja
 */
@ConfigurationProperties(prefix = "bank.exchange-api")
public record ExchangeApiProperties(boolean enabled, String url, Duration refreshInterval, Duration timeout) {

    public ExchangeApiProperties {
        if (refreshInterval == null) {
            refreshInterval = Duration.ofHours(1);
        }
        if (timeout == null) {
            timeout = Duration.ofSeconds(3);
        }
    }
}
