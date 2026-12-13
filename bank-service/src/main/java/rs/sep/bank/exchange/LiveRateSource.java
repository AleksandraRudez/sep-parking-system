package rs.sep.bank.exchange;

import java.math.BigDecimal;
import java.util.Map;

/** Izvor aktuelnog kursa. */
public interface LiveRateSource {

    /**
     * @return vrednost jedne jedinice valute u RSD, po kodu valute (npr. EUR -> 117.6471)
     * @throws RuntimeException ako kurs trenutno nije dostupan
     */
    Map<String, BigDecimal> fetchRatesToRsd();
}
