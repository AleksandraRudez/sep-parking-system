package rs.sep.parking.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

public final class HmacSigner {

    private static final Duration MAX_SKEW = Duration.ofMinutes(5);

    private final byte[] key;

    public HmacSigner(String secret) {
        this.key = secret.getBytes(StandardCharsets.UTF_8);
    }

    public String sign(String timestamp, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Nije moguće izračunati HMAC potpis.", e);
        }
    }

    public boolean verify(String timestamp, String body, String signature, Instant now) {
        if (timestamp == null || signature == null) {
            return false;
        }
        try {
            Instant sentAt = Instant.ofEpochSecond(Long.parseLong(timestamp));
            if (Duration.between(sentAt, now).abs().compareTo(MAX_SKEW) > 0) {
                return false;
            }
        } catch (NumberFormatException | java.time.DateTimeException e) {
            return false;
        }
        return MessageDigest.isEqual(sign(timestamp, body).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }
}
