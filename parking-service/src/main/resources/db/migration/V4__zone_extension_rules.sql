-- Pravila produzenja parking sesije i radno vreme naplate po zoni.
-- Podrazumevano je produzenje zabranjeno, dok se za zonu izricito ne dozvoli.
ALTER TABLE parking_zones ADD COLUMN extension_allowed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE parking_zones ADD COLUMN max_extensions INTEGER NOT NULL DEFAULT 0;
-- Najduze ukupno trajanje sesije, zajedno sa svim produzenjima
ALTER TABLE parking_zones ADD COLUMN max_total_minutes INTEGER;
-- NULL u oba polja znaci da se parking naplacuje 0-24
ALTER TABLE parking_zones ADD COLUMN charging_from TIME;
ALTER TABLE parking_zones ADD COLUMN charging_to TIME;

UPDATE parking_zones SET max_total_minutes = max_duration_minutes;
ALTER TABLE parking_zones ALTER COLUMN max_total_minutes SET NOT NULL;

-- Zone koje vec postoje u bazi. U praznu bazu iste vrednosti upisuje ParkingZoneSeeder.
UPDATE parking_zones
   SET charging_from = '07:00', charging_to = '21:00'
 WHERE code = 'A';

UPDATE parking_zones
   SET extension_allowed = TRUE, max_extensions = 2, max_total_minutes = 360,
       charging_from = '07:00', charging_to = '21:00'
 WHERE code = 'B';

UPDATE parking_zones
   SET extension_allowed = TRUE, max_extensions = 3, max_total_minutes = 720
 WHERE code = 'C';

ALTER TABLE parking_zones ADD CONSTRAINT ck_zone_max_extensions CHECK (max_extensions >= 0);
ALTER TABLE parking_zones ADD CONSTRAINT ck_zone_max_total CHECK (max_total_minutes >= max_duration_minutes);
ALTER TABLE parking_zones ADD CONSTRAINT ck_zone_charging_hours CHECK (
    (charging_from IS NULL AND charging_to IS NULL)
    OR (charging_from IS NOT NULL AND charging_to IS NOT NULL AND charging_from < charging_to));
