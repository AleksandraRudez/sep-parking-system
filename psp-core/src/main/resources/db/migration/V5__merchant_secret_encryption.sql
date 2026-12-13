-- Kljuc za potpis webhook-a se vise ne izvodi iz vrednosti u bazi, vec se cuva sifrovan (AES-256-GCM)
-- glavnim kljucem iz psp-core/.env. Postojeci prodavci se prevode pri pokretanju (MerchantSecretMigration).
ALTER TABLE merchant ADD COLUMN webhook_secret_enc VARCHAR(255);
COMMENT ON COLUMN merchant.api_key_hash IS 'HMAC(PSP_SECRETS_KEY, SHA-256(API_KEY)); bez glavnog kljuca neupotrebljiv';
