-- Provera statusa po GLOBAL_TRANSACTION_ID (tacka 6b specifikacije), uvek u okviru jednog prodavca.
CREATE INDEX ix_payment_transaction_merchant_gt ON payment_transaction (merchant_id, global_transaction_id);
