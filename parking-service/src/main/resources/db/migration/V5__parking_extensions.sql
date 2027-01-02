-- Produzenje parking sesije: svako produzenje je nova kupovina (svoj nalog i svoja PSP transakcija),
-- vezana za postojecu sesiju.
CREATE TABLE parking_extensions (
    id UUID PRIMARY KEY,
    session_id UUID NOT NULL REFERENCES parking_sessions(id),
    merchant_order_id VARCHAR(64) NOT NULL UNIQUE,
    psp_payment_id UUID,
    payment_url VARCHAR(1000),
    duration_minutes INTEGER NOT NULL CHECK (duration_minutes > 0),
    amount NUMERIC(12, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(32) NOT NULL,
    global_transaction_id VARCHAR(64),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE,
    -- Trag promene: kada je sesija isticala pre i posle ovog produzenja
    previous_expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    new_expires_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ix_parking_extension_session ON parking_extensions(session_id, created_at);
CREATE INDEX ix_parking_extension_status ON parking_extensions(status, created_at);
-- Najvise jedno zapoceto produzenje po sesiji, i kada bi provera u kodu zakazala
CREATE UNIQUE INDEX uq_parking_extension_waiting ON parking_extensions(session_id)
    WHERE status = 'WAITING_FOR_PAYMENT';
