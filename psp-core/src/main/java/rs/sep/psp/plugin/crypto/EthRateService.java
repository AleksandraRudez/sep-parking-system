package rs.sep.psp.plugin.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Trenutna vrednost 1 ETH u valuti naloga (Coinbase API, bez API kljuca; podrzava i RSD). */
@Service
public class EthRateService {

    private static final Logger log = LoggerFactory.getLogger(EthRateService.class);
    /** Toliko dugo se isti kurs koristi bez novog poziva, da mnogo istovremenih placanja ne optereti API. */
    private static final Duration FRESH = Duration.ofSeconds(30);

    private final RestClient restClient;
    private final CryptoProperties props;
    private final Clock clock;
    private volatile Rates rates;

    public EthRateService(RestClient.Builder builder, CryptoProperties props, Clock clock) {
        this.restClient = builder.build();
        this.props = props;
        this.clock = clock;
    }

    public BigDecimal rate(String currency) {
        String value = current().values().path(currency).asText("");
        if (value.isEmpty() || new BigDecimal(value).signum() <= 0) {
            throw new IllegalStateException("Nema kursa ETH za valutu " + currency);
        }
        return new BigDecimal(value);
    }

    private synchronized Rates current() {
        Instant now = clock.instant();
        if (rates != null && now.isBefore(rates.fetchedAt().plus(FRESH))) {
            return rates;
        }
        try {
            JsonNode body = restClient.get().uri(props.rateUrl()).retrieve().body(JsonNode.class);
            if (body == null || !body.path("data").path("rates").isObject()) {
                throw new IllegalStateException("neispravan odgovor");
            }
            rates = new Rates(body.path("data").path("rates"), now);
        } catch (RuntimeException e) {
            // Zastareo kurs bi znacio pogresan iznos, pa se koristi samo kratko
            if (rates == null || now.isAfter(rates.fetchedAt().plus(props.rateMaxAge()))) {
                throw new IllegalStateException("Kurs ETH nije dostupan", e);
            }
            log.warn("Kurs ETH nije osvezen ({}), koristi se kurs od {}", e.getMessage(), rates.fetchedAt());
        }
        return rates;
    }

    private record Rates(JsonNode values, Instant fetchedAt) {
    }
}
