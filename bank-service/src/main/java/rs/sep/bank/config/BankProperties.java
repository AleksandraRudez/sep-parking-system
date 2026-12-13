package rs.sep.bank.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Map;

/**
 * @param paymentUrlTtl  koliko dugo vazi forma za placanje
 * @param cardHmacKey    tajni kljuc kojim se racuna HMAC PAN-a i CVV-a
 * @param mobileAppUrl   URL lokalne aplikacije za mobilno bankarstvo
 * @param exchangeRates  kurs banke: vrednost jedne jedinice valute u RSD
 */
@ConfigurationProperties(prefix = "bank")
public record BankProperties(String publicUrl, Duration paymentUrlTtl, String cardHmacKey, String mobileAppUrl, Psp psp,
                             Map<String, BigDecimal> exchangeRates) {

    /**
     * @param id           oznaka PSP-a kome pripada hmacSecret (proverava se da li PSP zastupa prodavca)
     * @param callbackUrl  PSP endpoint na koji banka javlja ishod placanja
     * @param returnUrl    PSP stranica na koju se kupac vraca posle karticnog placanja
     * @param qrReturnUrl  PSP stranica na koju se kupac vraca posle QR placanja
     */
    public record Psp(String id, String hmacSecret, String callbackUrl, String returnUrl, String qrReturnUrl) {
    }
}
