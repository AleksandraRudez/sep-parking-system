-- Koji PSP zastupa prodavca. Banka prihvata zahtev za placanje samo od PSP-a koji zastupa tog prodavca.
ALTER TABLE acquirer_merchant ADD COLUMN psp_id VARCHAR(32);
UPDATE acquirer_merchant SET psp_id = 'PSP-SEP';
ALTER TABLE acquirer_merchant ALTER COLUMN psp_id SET NOT NULL;

-- Nacin placanja forme (CARD ili QR). Potreban je kada banka sama javlja PSP-u da je forma istekla.
ALTER TABLE payment_session ADD COLUMN payment_method VARCHAR(8) NOT NULL DEFAULT 'CARD';

-- Korisnik mobilnog bankarstva moze da ima vise racuna (i deviznih).
ALTER TABLE bank_account ADD COLUMN mobile_user_id BIGINT REFERENCES bank_mobile_user(id);
UPDATE bank_account a SET mobile_user_id = u.id FROM bank_mobile_user u WHERE u.account_id = a.id;
ALTER TABLE bank_mobile_user DROP COLUMN account_id;
CREATE INDEX ix_bank_account_mobile_user ON bank_account (mobile_user_id);
