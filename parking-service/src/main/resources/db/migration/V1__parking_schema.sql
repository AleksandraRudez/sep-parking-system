CREATE TABLE parking_accounts (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE parking_vehicles (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES parking_accounts(id),
    license_plate VARCHAR(12) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_parking_vehicle_account_plate UNIQUE (account_id, license_plate)
);

CREATE TABLE parking_zones (
    code VARCHAR(12) PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    hourly_rate NUMERIC(12, 2) NOT NULL,
    max_duration_minutes INTEGER NOT NULL,
    active BOOLEAN NOT NULL
);

CREATE TABLE parking_sessions (
    id UUID PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES parking_accounts(id),
    vehicle_id UUID NOT NULL REFERENCES parking_vehicles(id),
    zone_code VARCHAR(12) NOT NULL REFERENCES parking_zones(code),
    merchant_order_id VARCHAR(64) NOT NULL UNIQUE,
    psp_payment_id UUID,
    payment_url VARCHAR(1000),
    duration_minutes INTEGER NOT NULL,
    amount NUMERIC(12, 2) NOT NULL,
    status VARCHAR(32) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    expires_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ix_parking_vehicle_account ON parking_vehicles(account_id);
CREATE INDEX ix_parking_session_account_created ON parking_sessions(account_id, created_at DESC);
CREATE INDEX ix_parking_session_vehicle_status ON parking_sessions(vehicle_id, status);
