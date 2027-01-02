# sep-parking-system

Projekat iz predmeta Sistemi elektronskog plaćanja (2026/2027): online parking sistem i Payment Service Provider (PSP).

## Struktura

| Folder | Opis |
|---|---|
| `infra/` | Docker Compose za lokalni razvoj: PostgreSQL (baze `psp`, `parking`, `bank`, `keycloak`) i Keycloak |
| `psp-core/` | PSP jezgro: klijenti (merchanti), način plaćanja, pretplate (Spring Boot, port 8081) |
| `psp-dashboard/` | PSP Dashboard: administratorski i klijentski portal (React + TypeScript, port 5173) |
| `bank-service/` | Simulator Acquirer banke: računi, kartice i NBS IPS QR plaćanja (Spring Boot, port 8090) |
| `bank-mobile-app/` | React PWA demo mobilnog bankarstva: prijava, skeniranje i potvrda IPS QR plaćanja (port 5174) |
| `docs/` | Dizajn sistema: arhitektura, dijagrami sekvenci, statusi i model podataka ([docs/dizajn-sistema.md](docs/dizajn-sistema.md)) |
| `parking-service/` | Parking aplikacija: korisnički nalozi, vozila i aktivacija parking sesije nakon PSP uplate (Spring Boot, port 8071) |
| `demo-shop/` | Test prodavac koji se integriše sa PSP-om, zamena za parking sistem tokom razvoja (port 8070) |

## Pokretanje

### Tajne (lozinke, ključevi)

Lozinke i ključevi se **ne komituju**. Čuvaju se u `.env` fajlovima koji su u `.gitignore`; na git-u su samo šabloni `.env.example`.

Pre prvog pokretanja:
```
copy infra\.env.example infra\.env
copy psp-core\.env.example psp-core\.env
copy bank-service\.env.example bank-service\.env
copy demo-shop\.env.example demo-shop\.env
copy parking-service\.env.example parking-service\.env
```
pa u `.env` fajlove upisati vrednosti (dogovor u timu, ne preko git-a). Iste vrednosti moraju biti:
- `DB_PASSWORD` u svim fajlovima;
- `PSP_CORE_CLIENT_SECRET` u `infra\.env` i `psp-core\.env`;
- `BANK_PSP_HMAC_SECRET` u `psp-core\.env` i `bank-service\.env`.

`demo-shop\.env` se popunjava tek posle registracije klijenta "Demo Shop" (vidi [Plaćanje karticom](#plaćanje-karticom)).

### Varijanta A: bez Docker-a (Windows)

1. **PostgreSQL** (jednom): u Windows terminalu pokrenuti (umesto `LOZINKA` vrednost `DB_PASSWORD` iz `infra\.env`)
   ```
   "C:\Program Files\PostgreSQL\18\bin\psql.exe" -U postgres -v db_password=LOZINKA -f infra\postgres\create-databases.sql
   ```
2. **Keycloak**: skinuti [Keycloak 26.0.7](https://github.com/keycloak/keycloak/releases/download/26.0.7/keycloak-26.0.7.zip) i raspakovati u `%USERPROFILE%\tools\`, pa pokrenuti
   ```
   infra\keycloak\start-keycloak.cmd
   ```
3. **PSP Core**:
   ```
   cd psp-core
   mvnw.cmd spring-boot:run
   ```
4. **PSP Dashboard**:
   ```
   cd psp-dashboard
   npm install
   npm run dev
   ```
5. **Banka**:
   ```
   cd bank-service
   mvnw.cmd spring-boot:run
   ```
6. **Mobilno bankarstvo** (u novom terminalu):
   ```
   cd bank-mobile-app
   npm install
   npm run dev
   ```
7. **Demo Shop** (posle registracije, vidi ispod):
   ```
   cd demo-shop
   mvnw.cmd spring-boot:run
   ```
8. **Parking Service**: prvo pratiti podešavanje merchant naloga i baze u [parking-service/README.md](parking-service/README.md), zatim:
   ```
   cd parking-service
   ..\demo-shop\mvnw.cmd -f pom.xml spring-boot:run
   ```

### Varijanta B: Docker

```
cd infra
docker compose up -d
```

### Adrese i nalozi

- Keycloak: http://localhost:8180 (admin konzola: `admin` / `KEYCLOAK_ADMIN_PASSWORD` iz `infra\.env`)
- Realm `psp`, super admin: `superadmin` / `PSP_SUPERADMIN_PASSWORD` iz `infra\.env`
- PSP Core: http://localhost:8081
- PSP Dashboard: http://localhost:5173
- Demo mobilno bankarstvo: http://localhost:5174
- Parking Service: http://localhost:8071
- Banka: http://localhost:8090
- Demo Shop: http://localhost:8070

## PSP Core API

| Metoda | Putanja | Uloga | Opis |
|---|---|---|---|
| GET | `/api/admin/merchants` | SUPER_ADMIN | Lista klijenata |
| POST | `/api/admin/merchants` | SUPER_ADMIN | Registracija klijenta (vraća privremenu lozinku i API ključ, jednom) |
| GET | `/api/admin/payment-methods` | SUPER_ADMIN | Svi načini plaćanja koje PSP podržava |
| GET | `/api/merchant/me` | MERCHANT | Podaci o klijentu |
| PUT | `/api/merchant/me/urls` | MERCHANT | Izmena success/failed/error/webhook URL-ova |
| POST | `/api/merchant/me/api-key` | MERCHANT | Novi API ključ (stari prestaje da važi) |
| GET | `/api/merchant/me/payment-methods` | MERCHANT | Načini plaćanja i da li su aktivni |
| PUT | `/api/merchant/me/payment-methods/{code}` | MERCHANT | Aktivacija načina plaćanja |
| DELETE | `/api/merchant/me/payment-methods/{code}` | MERCHANT | Deaktivacija (mora ostati bar jedan aktivan) |

### API za sisteme prodavaca

Autentifikacija zaglavljima `X-Merchant-Id` i `X-Api-Key`.

| Metoda | Putanja | Opis |
|---|---|---|
| POST | `/api/v1/payments` | Inicijalizacija transakcije (`amount`, `currency`, `merchantOrderId`, `merchantTimestamp`); vraća `paymentUrl` na koji se preusmerava kupac. Ponovljen zahtev sa istim `merchantOrderId` vraća istu transakciju. |
| GET | `/api/v1/payments/{paymentId}` | Status transakcije |
| GET | `/api/v1/payments?merchantOrderId=...` | Status transakcije po broju naloga prodavca |

Ishod plaćanja PSP šalje i asinhrono, POST-om na webhook URL prodavca. Telo je potpisano: `X-Signature` = HMAC-SHA256(`X-Timestamp` + "." + telo), ključ je SHA-256 hash API ključa (hex).

## Plaćanje karticom

Tok: prodavac → PSP (`/api/v1/payments`) → kupac bira način plaćanja na PSP stranici → PSP traži od banke `PAYMENT_URL` (HMAC potpis) → kupac unosi karticu na stranici banke → banka rezerviše sredstva i javlja PSP-u → PSP javlja prodavcu (webhook) i vraća kupca na SUCCESS/FAILED/ERROR URL.

### Podešavanje test prodavca

1. U PSP Dashboard-u, kao super admin, registrovati klijenta:
   - Success URL: `http://localhost:8070/payment/success`
   - Failed URL: `http://localhost:8070/payment/failed`
   - Error URL: `http://localhost:8070/payment/error`
   - Webhook URL: `http://localhost:8070/api/psp/webhook`
   - Način plaćanja: Platna kartica
2. U koloni "Banka (MERCHANT_ID)" kliknuti **Poveži** i upisati `ACQ-1002`.
3. MERCHANT_ID i API ključ upisati u `demo-shop\.env` (`PSP_MERCHANT_ID`, `PSP_API_KEY`) i pokrenuti Demo Shop.

Banka pri prvom pokretanju upisuje prodavce `ACQ-1001` (Parking Servis d.o.o.) i `ACQ-1002` (Demo Shop d.o.o.).

### Test kartice

| Broj | Ime na kartici | Važi do | CVV | Stanje računa |
|---|---|---|---|---|
| `4242 4242 4242 4242` | Petar Petrovic | 12/29 | 123 | 100.000 RSD |
| `5555 5555 5555 4444` | Ana Anic | 06/28 | 456 | 500 RSD |
| `4000 0566 5566 5556` | Marko Markovic | 03/30 | 789 | 20.000 RSD |

Banka čuva samo HMAC broja kartice i CVV-a (ključ `BANK_CARD_HMAC_KEY`), nikad same brojeve.

Forma banke važi najviše 10 min, a kraće ako PSP transakcija (15 min) ističe ranije; PSP šalje banci svoj rok. Ako kupac ne uradi ništa ili zatvori stranicu banke, banka na svakih 30 s sama zatvara istekle forme (`EXPIRED`) i javlja ishod PSP-u, PSP upisuje `FAILED` i obaveštava parking, pa parking sesija prelazi u `PAYMENT_FAILED` i vozilo može ponovo da se parkira.

Pouzdanost obaveštenja:
- **Rekoncilijacija u PSP-u:** ako callback banke ne stigne, PSP na svakih 30 s sam pita banku za status plaćanja koja čekaju ishod.
- **Outbox za webhook:** konačan status i zadatak „obavesti prodavca” (`webhook_status`) upisuju se u istoj transakciji baze. Webhook se ponavlja sa sve dužim razmakom (10 s, 20 s, 40 s, ...) do 8 pokušaja, dok prodavac ne odgovori 2xx.
- **Provera u parkingu:** ako webhook ne stigne, parking na svakih 30 s sam pita PSP za status naloga koji čekaju uplatu i čuva `globalTransactionId`.
- **Prekinuta obrada u banci:** plaćanje koje ostane u `PROCESSING` duže od 60 s banka zatvara kao `ERROR`, bez naplate, i javlja PSP-u.
- **PSP nedostupan pri kupovini:** parking nalog ostaje sačuvan i može ponovo da se plati. Ako PSP za njega ne zna ni posle 2 min, nalog se zatvara i vozilo je slobodno.
- **Zastupanje:** banka prihvata zahtev samo od PSP-a koji zastupa prodavca (`acquirer_merchant.psp_id`, PSP šalje `pspId`).

OpenAPI specifikacije: [docs/openapi/acquirer-api.yaml](docs/openapi/acquirer-api.yaml) (PSP ↔ banka, ugovor CARD i QR plug-ina) i [docs/openapi/psp-merchant-api.yaml](docs/openapi/psp-merchant-api.yaml) (prodavac ↔ PSP, webhook).

## Plaćanje NBS IPS QR kodom

Tok: Parking Service → PSP → banka generiše NBS IPS QR nalog u RSD po kursu banke → kupac se prijavi u demo mobilno bankarstvo, skenira kod kamerom, učita njegovu sliku ili nalepi sliku/tekst, proveri primaoca i iznos, pa potvrdi plaćanje → banka prenosi sredstva i potpisanim callback-om javlja ishod PSP-u. Parking sesija se aktivira samo nakon potvrđenog `SUCCESS` ishoda.

Kurs: banka preračunava iznos u RSD po srednjem kursu sa današnje kursne liste NBS (`https://kurs.resenje.org/api/v1/rates/today`, bez API ključa), osvežava ga na sat vremena i, ako API nije dostupan, koristi poslednji preuzeti kurs, a ako ga nema, rezervni kurs iz `bank.exchange-rates`. Kurs i dinarski iznos se zaključavaju kada se nalog kreira, pa se QR kod ne menja dok kupac plaća. Podešavanja su u `bank.exchange-api` (`enabled: false` isključuje preuzimanje).

1. U PSP Dashboard-u aktivirati **IPS QR kod** za Parking Servis i povezati ga sa bankarskim merchant ID-jem `ACQ-1001`.
2. Pokrenuti `bank-service`, PSP Core, PSP Dashboard i `bank-mobile-app`.
3. U Parking Service-u započeti plaćanje i izabrati **IPS QR kod** na PSP stranici.
4. Na stranici banke otvoriti demo mobilnu aplikaciju. Na istom računaru možete napraviti screenshot QR koda pa ga učitati dugmetom **Učitaj sliku QR koda**, kopirati sliku i nalepiti je pomoću `Ctrl+V`, ili izabrati **Prikaži tekst QR naloga** i nalepiti tekst. Za kameru prikažite QR kod na drugom ekranu/uređaju.
5. Prijaviti se, proveriti primaoca i iznos, a zatim eksplicitno potvrditi plaćanje. Uspešan ishod automatski vraća bankarsku stranicu preko PSP-a do Parking Service-a.

Lokalni test nalozi za demo aplikaciju:

| Korisničko ime | Lozinka | Napomena |
|---|---|---|
| `petar` | `petar123` | Dovoljno sredstava; ima i devizni (EUR) račun, koji se u izboru računa prikazuje, ali se sa njega ne može platiti IPS QR kodom |
| `ana` | `ana123` | Nizak saldo; koristi se za proveru odbijanja zbog nedovoljno sredstava |
| `marko` | `marko123` | Dodatni test nalog |

Ovi nalozi su isključivo za lokalni simulator. Ne koristite stvarne bankarske podatke.

## Plaćanje kriptovalutom

Plaća se test ETH-om (nema stvarnu vrednost) na mreži Sepolia. Kurs se uzima sa Coinbase API-ja, a mreža čita preko javnih čvorova; za oba nije potreban nalog ni API ključ. Podešavanja su u `psp.crypto`.

1. U MetaMask-u napraviti dva naloga, npr. **Kupac** i **Parking**, i uključiti mrežu Sepolia.
2. Na nalog **Kupac** sa nekog Sepolia faucet-a uplatiti test ETH.
3. U PSP Dashboard-u kao super admin, u koloni **Kripto novčanik**, kliknuti **Poveži** i upisati javnu adresu naloga **Parking**.
4. Prijaviti se kao klijent i aktivirati način plaćanja **Kriptovaluta**.
5. U parkingu započeti kupovinu, izabrati **Kriptovaluta** i platiti iz MetaMask-a nalogom **Kupac**. Sesija postaje aktivna posle 3 potvrde mreže.

Privatni ključ i tajna fraza se ne upisuju nigde u sistem.
