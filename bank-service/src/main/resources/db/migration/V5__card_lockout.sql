-- Zastita od pogadjanja podataka kartice (CVV, datum, ime) kroz vise formi za placanje:
-- posle vise uzastopnih pogresnih pokusaja kartica se privremeno blokira.
ALTER TABLE bank_card ADD COLUMN failed_attempts INT NOT NULL DEFAULT 0;
ALTER TABLE bank_card ADD COLUMN blocked_until TIMESTAMPTZ;
