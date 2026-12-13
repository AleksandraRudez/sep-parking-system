package rs.sep.psp.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Zastita tajni prodavca u bazi PSP-a (PCI DSS zahtev 3: kljucevi se ne cuvaju u bazi u obliku koji je
 * dovoljan za zloupotrebu).
 * <p>
 * Ranije je u bazi bio SHA-256(API_KEY), a to je istovremeno i kljuc kojim PSP potpisuje webhook prodavcu.
 * Ko bi procitao bazu (backup, SQL pristup), mogao bi sam da potpise lazni "SUCCESS" webhook i aktivira
 * parking bez placanja. Sada:
 * <ul>
 *   <li>za proveru API kljuca u bazi stoji HMAC(glavni kljuc, SHA-256(API_KEY)): bez glavnog kljuca
 *       iz baze se ne moze ni proveriti ni dobiti kljuc,</li>
 *   <li>kljuc za potpis webhook-a (i dalje SHA-256(API_KEY), pa prodavci nista ne menjaju) cuva se
 *       sifrovan AES-256-GCM-om.</li>
 * </ul>
 * Glavni kljuc (PSP_SECRETS_KEY) je samo u psp-core/.env, nikad u bazi ni na git-u.
 */
@Component
public class MerchantKeyVault {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final byte[] encryptionKey;
    private final byte[] lookupKey;
    private final SecureRandom random = new SecureRandom();

    public MerchantKeyVault(@Value("${psp.secrets.key:}") String masterKey) {
        if (masterKey == null || masterKey.length() < 32) {
            throw new IllegalStateException("PSP_SECRETS_KEY nije podesen u psp-core/.env (najmanje 32 karaktera)");
        }
        byte[] master = masterKey.getBytes(StandardCharsets.UTF_8);
        // Iz jednog glavnog kljuca izvode se dva nezavisna kljuca za dve namene
        this.encryptionKey = hmac(master, "psp-merchant-secret-encryption");
        this.lookupKey = hmac(master, "psp-api-key-lookup");
    }

    /** Vrednost koja se cuva u bazi za proveru API kljuca (ulaz je SHA-256(API_KEY) u hex obliku). */
    public String apiKeyLookupHash(String apiKeySha256) {
        return HexFormat.of().formatHex(hmac(lookupKey, apiKeySha256));
    }

    public String encrypt(String plain) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv).put(encrypted).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** GCM proverava i integritet: izmenjena vrednost u bazi baca izuzetak umesto da vrati pogresan kljuc. */
    public String decrypt(String stored) {
        try {
            byte[] data = Base64.getDecoder().decode(stored);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"),
                    new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            return new String(cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Tajna prodavca ne moze da se desifruje (pogresan PSP_SECRETS_KEY?)", e);
        }
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
