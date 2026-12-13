-- Outbox za obavestenje prodavca (webhook). Konacan status transakcije i zadatak "obavesti prodavca" upisuju se
-- u istoj transakciji baze, pa se obavestenje ne gubi ni ako PSP padne pre slanja. Zakazani posao salje
-- webhook i ponavlja ga sa sve duzim razmakom dok prodavac ne odgovori 2xx ili dok se ne potrose pokusaji.
ALTER TABLE payment_transaction ADD COLUMN webhook_status          VARCHAR(16)  NOT NULL DEFAULT 'NONE';
ALTER TABLE payment_transaction ADD COLUMN webhook_attempts        INT          NOT NULL DEFAULT 0;
ALTER TABLE payment_transaction ADD COLUMN webhook_next_attempt_at TIMESTAMPTZ;
ALTER TABLE payment_transaction ADD COLUMN webhook_last_error      VARCHAR(300);

-- Za transakcije zavrsene pre ove izmene obavestenje je vec poslato ranijim mehanizmom
UPDATE payment_transaction SET webhook_status = 'SENT' WHERE status IN ('SUCCESS', 'FAILED', 'ERROR', 'EXPIRED');

CREATE INDEX ix_payment_transaction_webhook_due ON payment_transaction (webhook_status, webhook_next_attempt_at);
CREATE INDEX ix_payment_transaction_status_updated ON payment_transaction (status, updated_at);
