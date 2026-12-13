package rs.sep.bank.payment;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import rs.sep.bank.common.BankException;
import rs.sep.bank.exchange.ExchangeRateService;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class IpsQrCodeService {

    private static final Pattern ACCOUNT_FORMATTED = Pattern.compile("\\d{3}-\\d{13}-\\d{2}");
    private static final Pattern ACCOUNT_COMPACT = Pattern.compile("\\d{18}");
    private static final Pattern AMOUNT = Pattern.compile("RSD(\\d{1,12})(?:,(\\d{1,2}))?");
    private static final Pattern REFERENCE = Pattern.compile("00(\\d{18})");
    private static final String PURPOSE = "Uplata parking usluge";

    private final ExchangeRateService exchange;

    public IpsQrCodeService(ExchangeRateService exchange) {
        this.exchange = exchange;
    }

    public QrCode create(PaymentSession session) {
        var recipient = session.getMerchant().getAccount();
        if (!"RSD".equals(recipient.getCurrency())) {
            throw new BankException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "QR placanje zahteva dinarski racun primaoca");
        }
        String accountNumber = normalizeAndValidateAccountNumber(recipient.getAccountNumber());
        if (accountNumber == null) {
            throw new BankException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Racun primaoca nije ispravan za NBS IPS QR kod");
        }
        String recipientName = recipient.getOwnerName();
        if (recipientName == null || recipientName.isBlank() || recipientName.length() > 70
                || recipientName.contains("|") || recipientName.chars().anyMatch(Character::isISOControl)) {
            throw new BankException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Naziv primaoca ne moze da se koristi u NBS IPS QR kodu");
        }
        // Iznos u RSD je zakljucan pri kreiranju naloga, pa se QR kod ne menja kada se kurs promeni
        BigDecimal amount = (session.getAmountRsd() != null ? session.getAmountRsd()
                : exchange.convert(session.getAmount(), session.getCurrency(), "RSD"))
                .setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() <= 0 || amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw new BankException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Iznos nije podrzan u NBS IPS QR kodu");
        }
        String payload = "K:PR|V:01|C:1|R:" + accountNumber
                + "|N:" + recipientName
                + "|I:RSD" + amount.toPlainString().replace('.', ',')
                + "|SF:289|S:" + PURPOSE
                + "|RO:00" + session.getQrReference();
        return new QrCode(payload, amount, accountNumber, recipientName, session.getQrReference());
    }

    public ParsedPayload parse(String payload) {
        if (payload == null || payload.length() > 512 || payload.endsWith("|")) {
            throw invalidPayload();
        }
        String[] fields = payload.split("\\|", -1);
        String[] expectedTags = {"K", "V", "C", "R", "N", "I", "SF", "S", "RO"};
        if (fields.length != expectedTags.length) {
            throw invalidPayload();
        }
        String[] values = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            int separator = fields[i].indexOf(':');
            if (separator <= 0 || !expectedTags[i].equals(fields[i].substring(0, separator))) {
                throw invalidPayload();
            }
            values[i] = fields[i].substring(separator + 1);
        }
        Matcher amountMatcher = AMOUNT.matcher(values[5]);
        Matcher referenceMatcher = REFERENCE.matcher(values[8]);
        String accountNumber = normalizeAccountNumber(values[3]);
        if (!"PR".equals(values[0]) || !"01".equals(values[1]) || !"1".equals(values[2])
                || accountNumber == null || values[4].isBlank() || values[4].length() > 70
                || !amountMatcher.matches() || !"289".equals(values[6]) || !PURPOSE.equals(values[7])
                || !referenceMatcher.matches()) {
            throw invalidPayload();
        }
        BigDecimal amount;
        try {
            amount = new BigDecimal(values[5].substring(3).replace(',', '.'));
        } catch (NumberFormatException exception) {
            throw invalidPayload();
        }
        if (amount.signum() <= 0 || amount.compareTo(new BigDecimal("999999999999.99")) > 0) {
            throw invalidPayload();
        }
        return new ParsedPayload(accountNumber, values[4], amount, referenceMatcher.group(1));
    }

    private static String normalizeAccountNumber(String value) {
        if (value == null) {
            return null;
        }
        if (ACCOUNT_FORMATTED.matcher(value).matches()) {
            value = value.substring(0, 3) + value.substring(4, 17) + value.substring(18);
        }
        if (!ACCOUNT_COMPACT.matcher(value).matches()) {
            return null;
        }
        return normalizeAndValidateAccountNumber(value);
    }

    private static String normalizeAndValidateAccountNumber(String value) {
        if (value == null) {
            return null;
        }
        String compact = value.replaceAll("[-\\s]", "");
        if (!ACCOUNT_COMPACT.matcher(compact).matches()) {
            return null;
        }
        String accountWithoutControl = compact.substring(0, 16);
        int expectedControl = 98 - mod97(accountWithoutControl + "00");
        int actualControl;
        try {
            actualControl = Integer.parseInt(compact.substring(16));
        } catch (NumberFormatException exception) {
            return null;
        }
        return actualControl == expectedControl ? compact : null;
    }

    private static int mod97(String digits) {
        int remainder = 0;
        for (int i = 0; i < digits.length(); i++) {
            remainder = (remainder * 10 + digits.charAt(i) - '0') % 97;
        }
        return remainder;
    }

    public String imageDataUri(String payload) {
        try {
            var hints = Map.of(
                    EncodeHintType.CHARACTER_SET, "UTF-8",
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            var matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 320, 320, hints);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", output);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(output.toByteArray());
        } catch (WriterException | IOException exception) {
            throw new IllegalStateException("Nije moguce generisati NBS IPS QR sliku", exception);
        }
    }

    private static BankException invalidPayload() {
        return new BankException(HttpStatus.BAD_REQUEST, "NBS IPS QR kod nije ispravan");
    }

    public record QrCode(String payload, BigDecimal amountRsd, String accountNumber, String recipientName,
                         String reference) {
    }

    public record ParsedPayload(String accountNumber, String recipientName, BigDecimal amountRsd,
                                String reference) {
    }
}
