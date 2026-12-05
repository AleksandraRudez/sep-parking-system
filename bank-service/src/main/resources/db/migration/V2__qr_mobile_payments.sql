ALTER TABLE payment_session ADD COLUMN qr_reference VARCHAR(18);

WITH generated_refs AS (
    SELECT id, LPAD(ROW_NUMBER() OVER (ORDER BY id)::TEXT, 18, '0') AS qr_reference
      FROM payment_session
)
UPDATE payment_session s
   SET qr_reference = generated_refs.qr_reference
  FROM generated_refs
 WHERE s.id = generated_refs.id;

ALTER TABLE payment_session ALTER COLUMN qr_reference SET NOT NULL;
ALTER TABLE payment_session ADD CONSTRAINT uq_payment_session_qr_reference UNIQUE (qr_reference);

CREATE TABLE bank_mobile_user (
    id             BIGSERIAL PRIMARY KEY,
    username       VARCHAR(50)  NOT NULL UNIQUE,
    password_hash  VARCHAR(100) NOT NULL,
    account_id     BIGINT       NOT NULL UNIQUE REFERENCES bank_account(id)
);
