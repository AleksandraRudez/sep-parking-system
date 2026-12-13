package rs.sep.psp.common;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MerchantKeyVaultTest {

    private final MerchantKeyVault vault = new MerchantKeyVault("test-master-key-0123456789abcdef0123");

    @Test
    void encryptedSecretRoundTripsButIsNotStoredInPlainText() {
        String stored = vault.encrypt("webhook-key");

        assertThat(stored).doesNotContain("webhook-key");
        assertThat(vault.decrypt(stored)).isEqualTo("webhook-key");
        // Nasumican IV: ista vrednost se svaki put sifruje drugacije
        assertThat(vault.encrypt("webhook-key")).isNotEqualTo(stored);
    }

    @Test
    void tamperedCiphertextIsRejected() {
        byte[] data = Base64.getDecoder().decode(vault.encrypt("webhook-key"));
        data[data.length - 1] ^= 1;

        assertThatThrownBy(() -> vault.decrypt(Base64.getEncoder().encodeToString(data)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void lookupHashDependsOnMasterKey() {
        MerchantKeyVault other = new MerchantKeyVault("another-master-key-0123456789abcdef");

        assertThat(vault.apiKeyLookupHash("abc")).isEqualTo(vault.apiKeyLookupHash("abc")).hasSize(64)
                .isNotEqualTo(other.apiKeyLookupHash("abc"));
    }

    @Test
    void refusesToStartWithoutMasterKey() {
        assertThatThrownBy(() -> new MerchantKeyVault("")).isInstanceOf(IllegalStateException.class);
    }
}
