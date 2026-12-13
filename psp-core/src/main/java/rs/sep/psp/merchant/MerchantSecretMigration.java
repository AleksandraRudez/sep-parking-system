package rs.sep.psp.merchant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import rs.sep.psp.common.MerchantKeyVault;

/**
 * Jednokratno prevodi prodavce registrovane pre V5 migracije: u bazi je bio SHA-256(API_KEY), sto je ujedno
 * i kljuc za potpis webhook-a. Taj kljuc se sada sifruje, a za proveru API kljuca ostaje samo HMAC.
 * API kljucevi prodavaca se ne menjaju, pa parking i Demo Shop rade bez ikakve izmene .env fajlova.
 */
@Component
public class MerchantSecretMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MerchantSecretMigration.class);

    private final MerchantRepository merchants;
    private final MerchantKeyVault vault;

    public MerchantSecretMigration(MerchantRepository merchants, MerchantKeyVault vault) {
        this.merchants = merchants;
        this.vault = vault;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (Merchant m : merchants.findAll()) {
            if (m.getWebhookSecretEnc() == null) {
                String sha256 = m.getApiKeyHash();
                m.changeApiKey(vault.apiKeyLookupHash(sha256), vault.encrypt(sha256));
                log.info("Tajne prodavca {} prebacene u sifrovan oblik", m.getMerchantId());
            }
        }
    }
}
