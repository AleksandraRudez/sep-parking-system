package rs.sep.bank.payment;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.junit.jupiter.api.Test;
import rs.sep.bank.account.Account;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.exchange.ExchangeRateService;
import rs.sep.bank.merchant.AcquirerMerchant;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IpsQrCodeServiceTest {

    private final IpsQrCodeService service = new IpsQrCodeService(new ExchangeRateService(
            new BankProperties(null, null, null, null, null,
                    Map.of("RSD", BigDecimal.ONE, "EUR", new BigDecimal("117.20")))));

    @Test
    void lockedRateIsUsedSoQrCodeDoesNotChangeWhenRateChanges() {
        PaymentSession session = session("10.00", "EUR");
        // Kurs zakljucan pri kreiranju naloga razlikuje se od trenutnog kursa u servisu (117.20)
        session.lockExchangeRate(new BigDecimal("118.00"));

        IpsQrCodeService.QrCode qr = service.create(session);

        assertThat(qr.amountRsd()).isEqualByComparingTo("1180.00");
        assertThat(qr.payload()).contains("|I:RSD1180,00|");
    }

    @Test
    void createsRsdIpsPayloadUsingTheOfficialFieldOrder() {
        PaymentSession session = session("10.00", "EUR");

        IpsQrCodeService.QrCode qr = service.create(session);

        assertThat(qr.amountRsd()).isEqualByComparingTo("1172.00");
        assertThat(qr.payload()).isEqualTo("K:PR|V:01|C:1|R:265000000000100111"
                + "|N:Parking Servis d.o.o.|I:RSD1172,00|SF:289|S:Uplata parking usluge"
                + "|RO:00" + session.getQrReference());
        assertThat(service.parse(qr.payload()).amountRsd()).isEqualByComparingTo("1172.00");
    }

    @Test
    void generatedImageDecodesToTheExactPayload() throws Exception {
        String payload = service.create(session("250.00", "RSD")).payload();
        String dataUri = service.imageDataUri(payload);
        byte[] imageBytes = Base64.getDecoder().decode(dataUri.substring(dataUri.indexOf(',') + 1));
        var image = ImageIO.read(new ByteArrayInputStream(imageBytes));

        String decoded = new MultiFormatReader().decode(
                new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)))).getText();

        assertThat(decoded).isEqualTo(payload);
    }

    @Test
    void rejectsMalformedOrTamperedPayloads() {
        String payload = service.create(session("250.00", "RSD")).payload();

        assertThatThrownBy(() -> service.parse(payload + "|"))
                .isInstanceOf(BankException.class)
                .hasMessageContaining("nije ispravan");
        assertThatThrownBy(() -> service.parse(payload.replace("RSD250,00", "EUR250,00")))
                .isInstanceOf(BankException.class);
    }

    @Test
    void rejectsAccountWithInvalidControlDigits() {
        Account recipient = new Account("265-0000000001001-44", "Parking Servis d.o.o.", "RSD", BigDecimal.ZERO);
        AcquirerMerchant merchant = new AcquirerMerchant("ACQ-1001", "Parking Servis d.o.o.", recipient, "PSP-SEP");
        PaymentSession session = new PaymentSession(merchant, new BigDecimal("250.00"), "RSD", "000001",
                java.time.Instant.parse("2026-12-05T12:00:00Z"),
                java.time.Instant.parse("2026-12-05T12:00:00Z"),
                java.time.Instant.parse("2026-12-05T12:15:00Z"));

        assertThatThrownBy(() -> service.create(session))
                .isInstanceOf(BankException.class)
                .hasMessageContaining("nije ispravan");
    }

    private static PaymentSession session(String amount, String currency) {
        Account recipient = new Account("265-0000000001001-11", "Parking Servis d.o.o.", "RSD", BigDecimal.ZERO);
        AcquirerMerchant merchant = new AcquirerMerchant("ACQ-1001", "Parking Servis d.o.o.", recipient, "PSP-SEP");
        Instant now = Instant.parse("2026-12-05T12:00:00Z");
        return new PaymentSession(merchant, new BigDecimal(amount), currency, "000001", now, now,
                now.plusSeconds(900));
    }
}
