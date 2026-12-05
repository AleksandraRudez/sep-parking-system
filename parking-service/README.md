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

KT1 ne obuhvata produženje aktivne sesije, obaveštenja o isteku, istoriju plaćanja ni dodatne načine plaćanja.
