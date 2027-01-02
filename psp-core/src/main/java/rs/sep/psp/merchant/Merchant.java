package rs.sep.psp.merchant;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** Klijent PSP-a (npr. parking sistem). */
@Entity
@Table(name = "merchant")
public class Merchant {

    @Id
    private UUID id;

    /** Javni identifikator koji klijent salje uz svaki zahtev (MERCHANT_ID iz tabele 1). */
    @Column(nullable = false, unique = true)
    private String merchantId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false, unique = true)
    private String keycloakUserId;

    /** HMAC(PSP_SECRETS_KEY, SHA-256(API_KEY)); sam kljuc se nikad ne cuva. */
    @Column(nullable = false)
    private String apiKeyHash;

    /** Kljuc za potpis webhook-a, sifrovan AES-GCM-om (vidi MerchantKeyVault). */
    private String webhookSecretEnc;

    @Embedded
    private MerchantUrls urls;

    /** MERCHANT_ID koji je Acquirer banka dodelila ovom prodavcu (tabela 2 u specifikaciji). */
    private String acquirerMerchantId;

    /** Ethereum adresa na koju prodavac prima kripto uplate. */
    private String cryptoWalletAddress;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt;

    protected Merchant() {
    }

    public Merchant(String merchantId, String name, String email, String keycloakUserId,
                    String apiKeyHash, MerchantUrls urls) {
        this(merchantId, name, email, keycloakUserId, apiKeyHash, null, urls);
    }

    public Merchant(String merchantId, String name, String email, String keycloakUserId,
                    String apiKeyHash, String webhookSecretEnc, MerchantUrls urls) {
        this.webhookSecretEnc = webhookSecretEnc;
        this.id = UUID.randomUUID();
        this.merchantId = merchantId;
        this.name = name;
        this.email = email;
        this.keycloakUserId = keycloakUserId;
        this.apiKeyHash = apiKeyHash;
        this.urls = urls;
        this.createdAt = Instant.now();
    }

    public void changeUrls(MerchantUrls urls) {
        this.urls = urls;
    }

    public void changeAcquirerMerchantId(String acquirerMerchantId) {
        this.acquirerMerchantId = acquirerMerchantId;
    }

    public void changeCryptoWalletAddress(String cryptoWalletAddress) {
        this.cryptoWalletAddress = cryptoWalletAddress;
    }

    public void changeApiKey(String apiKeyHash, String webhookSecretEnc) {
        this.apiKeyHash = apiKeyHash;
        this.webhookSecretEnc = webhookSecretEnc;
    }

    public UUID getId() { return id; }
    public String getMerchantId() { return merchantId; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getKeycloakUserId() { return keycloakUserId; }
    public String getApiKeyHash() { return apiKeyHash; }
    public String getWebhookSecretEnc() { return webhookSecretEnc; }
    public MerchantUrls getUrls() { return urls; }
    public String getAcquirerMerchantId() { return acquirerMerchantId; }
    public String getCryptoWalletAddress() { return cryptoWalletAddress; }
    public boolean isActive() { return active; }
    public Instant getCreatedAt() { return createdAt; }
}
