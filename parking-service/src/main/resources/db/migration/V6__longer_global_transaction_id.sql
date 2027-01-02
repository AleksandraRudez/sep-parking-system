-- Kod kripto placanja je GLOBAL_TRANSACTION_ID hash transakcije na mrezi (0x + 64 znaka), duzi od 64
ALTER TABLE parking_sessions ALTER COLUMN global_transaction_id TYPE VARCHAR(100);
ALTER TABLE parking_extensions ALTER COLUMN global_transaction_id TYPE VARCHAR(100);
