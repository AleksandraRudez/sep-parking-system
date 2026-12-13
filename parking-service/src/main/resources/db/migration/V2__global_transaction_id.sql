-- Jedinstveni identifikator transakcije koji dodeli servis za placanje (kod banke GLOBAL_TRANSACTION_ID).
-- Parking ga dobija od PSP-a (webhook ili provera statusa) i cuva uz parking sesiju.
ALTER TABLE parking_sessions ADD COLUMN global_transaction_id VARCHAR(64);

-- Zakazani posao trazi sesije koje cekaju uplatu
CREATE INDEX ix_parking_session_status_created ON parking_sessions(status, created_at);
