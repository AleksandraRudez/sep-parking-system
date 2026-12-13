package rs.sep.bank.exchange;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Preuzima danasnju kursnu listu Narodne banke Srbije (javni API kurs.resenje.org, bez API kljuca).
 * Koristi se srednji kurs; kurs je dat za {@code parity} jedinica valute (npr. 100 JPY), pa se deli.
 */
@Component
public class NbsRateClient implements LiveRateSource {

    private final RestClient restClient;
    private final String url;

    public NbsRateClient(ExchangeApiProperties props, RestClient.Builder builder) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(props.timeout());
        requestFactory.setReadTimeout(props.timeout());
        this.restClient = builder.requestFactory(requestFactory).build();
        this.url = props.url();
    }

    @Override
    public Map<String, BigDecimal> fetchRatesToRsd() {
        RatesResponse response = restClient.get().uri(url).retrieve().body(RatesResponse.class);
        if (response == null || response.rates() == null || response.rates().isEmpty()) {
            throw new IllegalStateException("Kursna lista je prazna");
        }
        return toRatesPerUnit(response.rates());
    }

    static Map<String, BigDecimal> toRatesPerUnit(List<Rate> rates) {
        Map<String, BigDecimal> result = new HashMap<>();
        for (Rate rate : rates) {
            if (rate.code() == null || rate.exchangeMiddle() == null || rate.exchangeMiddle().signum() <= 0) {
                continue;
            }
            int parity = rate.parity() == null || rate.parity() <= 0 ? 1 : rate.parity();
            result.put(rate.code(), rate.exchangeMiddle().divide(BigDecimal.valueOf(parity), 6, RoundingMode.HALF_UP));
        }
        return result;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RatesResponse(List<Rate> rates) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Rate(String code, String date, Integer parity,
                @JsonProperty("exchange_middle") BigDecimal exchangeMiddle) {
    }
}
