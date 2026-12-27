# Parking Service

Samostalni web servis za KT1: korisnički nalozi, registarske oznake, parking zone i pokretanje parking sesije uz PSP naplatu.

## Pokretanje

1. Pokrenuti PostgreSQL iz `infra/` i proveriti da postoji baza `parking`.
2. Napraviti PSP merchant nalog za parking servis. Podesiti:
   - success, failed i error URL: `http://localhost:8071/payment/result`
   - webhook URL: `http://localhost:8071/api/psp/webhook`
   - Acquirer merchant ID: `ACQ-1001`
3. Kopirati `.env.example` u `.env` i uneti `DB_PASSWORD`, `PSP_MERCHANT_ID` i `PSP_API_KEY`.
4. Pokrenuti aplikaciju:

   ```powershell
   cd parking-service
   ..\demo-shop\mvnw.cmd -f pom.xml spring-boot:run
   ```

5. Otvoriti `http://localhost:8071`, napraviti korisnički nalog i dodati vozilo.

Flyway kreira tabele, a servis pri prvom pokretanju ubacuje demonstracione zone A, B i C. Njihove cene i maksimalna trajanja su početni test podaci, ne podaci zvaničnog cenovnika.

Parking nalog ostaje u statusu čekanja dok PSP ne potvrdi uplatu. Potvrda se proverava HMAC potpisanim webhook-om; povratak kupca sa PSP stranice nije sam po sebi dokaz plaćanja. Kod prekida veze korisnik može ponoviti inicijalizaciju za isti merchant order ID.

## Produženje sesije

Svako produženje je nova kupovina (`parking_extensions`, nalog `PARK-EXT-...`) sa svojom PSP transakcijom, vezana za postojeću sesiju. Pravila su po zoni: da li je dozvoljeno, najviše puta, najduže ukupno trajanje i radno vreme naplate.

- Sesija se produžava samo posle potvrđenog `SUCCESS`; neuspeh ne menja već plaćeno vreme.
- **Istovremeni zahtevi:** sesija ima najviše jedno započeto produženje. Ponovljen isti zahtev nastavlja isto plaćanje, a drugačiji se odbija.
- **Istek tokom plaćanja:** ako je produženje započeto dok je sesija bila aktivna, uplata važi i kada potvrda stigne posle isteka, a vreme se dodaje na stari istek. Ako bi i novi istek već prošao, produženje dobija status `REFUND_REQUIRED`. Dok plaćanje traje, za isto vozilo ne može da se kupi nova sesija.

Obaveštenja o isteku i sam povraćaj novca još nisu urađeni.
