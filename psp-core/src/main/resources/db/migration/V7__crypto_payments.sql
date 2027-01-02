-- Novcanik (javna Ethereum adresa) na koji prodavac prima kripto uplate. Privatni kljuc PSP nema i ne treba mu.
ALTER TABLE merchant ADD COLUMN crypto_wallet_address VARCHAR(42);

-- Kod kripto placanja je GLOBAL_TRANSACTION_ID hash transakcije na mrezi (0x + 64 znaka)
ALTER TABLE payment_transaction ALTER COLUMN global_transaction_id TYPE VARCHAR(100);

-- Kripto deo PSP transakcije: koliko i gde kupac treba da posalje i koja transakcija na mrezi je to platila.
CREATE TABLE crypto_payment (
    transaction_id  UUID PRIMARY KEY REFERENCES payment_transaction(id),
    wallet_address  VARCHAR(42)    NOT NULL,
    -- Iznos u wei (1 ETH = 10^18 wei); jedinstven za novcanik, pa se uplata po njemu prepoznaje
    amount_wei      NUMERIC(38, 0) NOT NULL CHECK (amount_wei > 0),
    -- Kurs po kome je iznos preracunat: vrednost 1 ETH u valuti naloga
    rate            NUMERIC(24, 8) NOT NULL,
    status          VARCHAR(16)    NOT NULL,
    -- Sledeci blok koji treba pregledati; posle pada PSP nastavlja odavde i ne propusta uplate
    next_block      BIGINT         NOT NULL,
    expires_at      TIMESTAMPTZ    NOT NULL,
    tx_hash         VARCHAR(66) UNIQUE,
    payer_address   VARCHAR(42),
    block_number    BIGINT,
    block_time      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_crypto_wallet_amount UNIQUE (wallet_address, amount_wei)
);

CREATE INDEX ix_crypto_payment_status ON crypto_payment (status);
