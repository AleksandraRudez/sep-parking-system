-- Valuta u kojoj je parking naplacen (specifikacija: posle uplate se cuvaju iznos i valuta).
-- Svi dosadasnji nalozi su bili u RSD.
ALTER TABLE parking_sessions ADD COLUMN currency VARCHAR(3) NOT NULL DEFAULT 'RSD';
