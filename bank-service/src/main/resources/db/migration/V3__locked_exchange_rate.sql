-- Kurs i dinarski iznos se odredjuju jednom, kada PSP zatrazi nalog za placanje. Tako se IPS QR kod
-- (iznos u RSD) ne menja dok kupac skenira i potvrdjuje placanje, iako se kurs u medjuvremenu promeni.
ALTER TABLE payment_session ADD COLUMN rate_to_rsd NUMERIC(19, 6);
ALTER TABLE payment_session ADD COLUMN amount_rsd  NUMERIC(17, 2);
