# Online parking sistem i PSP: dizajn sistema

Dijagrami se prikazuju direktno na GitHub-u (Mermaid).

## Komponente sistema

Sistem čini šest aplikacija. Svaki servis ima svoju bazu: PSP, banka i parking ne dele tabele, nego se povezuju isključivo preko API poziva i dogovorenih identifikatora.

| Komponenta | Tehnologija · port | Baza | Odgovornost | Student |
|---|---|---|---|---|
| **Parking Service** | Spring Boot · `8071` | `parking` | Korisnici, vozila, zone i cenovnik, obračun cene, parking sesija. Klijent (prodavac) PSP-a. | S3 |
| **PSP Core** | Spring Boot · `8081` | `psp` | Klijenti, pretplate na načine plaćanja, PSP transakcije, stranica za izbor načina plaćanja, plugin-ovi (CARD, QR, CRYPTO), webhook prema prodavcu. | S1 S2 S3 |
| **PSP Dashboard** | React + TS · `5173` | — | Administratorski portal (registracija klijenata) i klijentski portal (metode plaćanja, URL-ovi, API ključ). | S1 |
| **Keycloak** | Keycloak 26 · `8180` | `keycloak` | Prijava super admina i klijenata u Dashboard, obavezna promena lozinke pri prvoj prijavi. | S1 |
| **Acquirer banka** | Spring Boot · `8090` | `bank` | Računi, kartice, forma za plaćanje karticom (PAYMENT_URL), rezervacija sredstava, IPS QR nalozi. | S2 S3 |
| **Mobilno bankarstvo** | React PWA · `5174` | (banka) | Prijava kupca, skeniranje IPS QR koda i potvrda plaćanja sa računa ulogovanog korisnika. | S3 |
| **Demo Shop** | Spring Boot · `8070` | — | Drugi klijent PSP-a. Pokazuje da PSP nije vezan za parking sistem. | S2 |

## Dijagram arhitekture

Pune strelice su serverski pozivi (REST), isprekidane su preusmeravanja kupčevog browsera. Na svakoj strelici piše kako se pozivalac autentifikuje.

```mermaid
flowchart LR
  K(["Kupac<br/>(browser)"])
  ADM(["Super admin /<br/>klijent PSP-a"])
  MOB["Mobilno bankarstvo<br/>React PWA :5174"]

  subgraph PARK["Parking sistem"]
    PS["Parking Service<br/>:8071"]
    PDB[("parking DB")]
    PS --- PDB
  end

  subgraph PSPSYS["Payment Service Provider"]
    DASH["PSP Dashboard<br/>React :5173"]
    CORE["PSP Core :8081<br/>PaymentService + PluginRegistry"]
    CARD["CARD plugin"]
    QR["QR plugin"]
    CRY["CRYPTO plugin"]
    FUT["PayPal<br/>(KO)"]
    PSPDB[("psp DB")]
    KC["Keycloak :8180"]
    CORE --- CARD
    CORE --- QR
    CORE --- CRY
    CORE -.- FUT
    CORE --- PSPDB
  end

  subgraph BANK["Acquirer banka"]
    BS["Bank Service :8090<br/>forma za plaćanje, računi"]
    BDB[("bank DB")]
    BS --- BDB
  end

  SHOP["Demo Shop :8070<br/>(drugi klijent)"]

  K -->|"prijava, zona, vozilo, trajanje"| PS
  PS -->|"REST /api/v1/payments<br/>X-Merchant-Id + X-Api-Key"| CORE
  CORE -->|"webhook ishoda<br/>HMAC potpis"| PS
  SHOP -->|"REST /api/v1/payments"| CORE
  CARD -->|"REST /api/acquirer/payments<br/>HMAC zajednička tajna"| BS
  QR -->|"REST /api/acquirer/payments/qr"| BS
  BS -->|"callback ishoda<br/>HMAC"| CORE
  ADM --> DASH
  DASH -->|"JWT (OIDC)"| CORE
  DASH -->|"prijava"| KC
  CORE -->|"Admin API, kreiranje klijenta"| KC
  MOB -->|"sesija + CSRF"| BS
  CRY -->|"JSON-RPC, samo čitanje"| ETH["Ethereum Sepolia<br/>(javni čvorovi)"]
  CRY -->|"kurs ETH"| RATE["Coinbase API"]
  K -.->|"redirect: izbor metode"| CORE
  K -.->|"redirect: PAYMENT_URL"| BS
```

### Labava sprega PSP-a

PSP ne zna ništa o parkingu. Prodavac šalje samo iznos, valutu i svoj broj naloga, a ishod dobija preko webhook-a i status API-ja. Demo Shop koristi isti API.

### Plugin po načinu plaćanja

Svaki način plaćanja implementira interfejs `PaymentPlugin` (`start`, `checkStatus`). `PluginRegistry` skuplja sve implementacije, pa novi način plaćanja ne menja jezgro.

### Podaci o kartici samo u banci

Kupac unosi karticu na stranici banke. Ni parking ni PSP nikada ne vide PAN ni CVV, pa su van opsega gde se čuvaju podaci o karticama.

## Dijagram sekvenci: plaćanje platnom karticom (uspešan tok)

Brojevi koraka prate tekst, a koraci 1–6 iz specifikacije su označeni u porukama. Sesija se aktivira tek kada PSP potvrdi uplatu; povratak kupca preko redirect-a nije dovoljan dokaz.

```mermaid
sequenceDiagram
  autonumber
  actor K as Kupac (browser)
  participant P as Parking Service
  participant PSP as PSP Core
  participant B as Acquirer banka
  K->>P: POST /parking-sessions (registarska oznaka, zona, trajanje)
  P->>P: obračun cene, ParkingSession WAITING_FOR_PAYMENT, merchantOrderId = PARK-uuid
  P->>PSP: [korak 1] POST /api/v1/payments, zaglavlja X-Merchant-Id i X-Api-Key, telo amount, currency, merchantOrderId, merchantTimestamp
  PSP->>PSP: provera valute i timestamp-a (±15 min), PaymentTransaction CREATED
  PSP-->>P: paymentId, paymentUrl (/checkout/id)
  P-->>K: redirect na PSP
  K->>PSP: GET /checkout/id
  PSP-->>K: samo načini plaćanja koje je prodavac aktivirao
  K->>PSP: POST /checkout/id, method=CARD
  PSP->>PSP: [korak 2] SELECT FOR UPDATE, CREATED u PENDING, novi STAN i PSP_TIMESTAMP
  PSP->>B: POST /api/acquirer/payments (HMAC) PSP_ID, MERCHANT_ID, AMOUNT, CURRENCY, STAN, PSP_TIMESTAMP, rok transakcije
  B->>B: [korak 3] provera HMAC potpisa, MERCHANT_ID i da li PSP zastupa prodavca, PaymentSession CREATED, važi najviše 10 min (ne duže od roka PSP transakcije)
  B-->>PSP: PAYMENT_ID, PAYMENT_URL
  PSP-->>K: redirect na PAYMENT_URL (/pay/id)
  K->>B: GET /pay/id
  B-->>K: forma: prodavac, iznos (nije polje forme), logoi Visa i Mastercard, rok važenja
  K->>B: [korak 4] POST /pay/id: PAN, ime, MM/YY, CVV, CSRF token
  B->>B: provera formata: Luhn, MM/YY, istek, CVV (pokušaj se ne troši)
  B->>B: claim: CREATED u PROCESSING, uspeva samo jednom
  B->>B: [korak 5] HMAC(PAN) i HMAC(CVV) se porede sa bazom, rezervacija sredstava jednim UPDATE-om
  B->>B: SUCCESS, GLOBAL_TRANSACTION_ID, ACQUIRER_TIMESTAMP
  B->>PSP: [korak 6] POST /api/acquirer/callback (HMAC): status, STAN, GLOBAL_TRANSACTION_ID, ACQUIRER_TIMESTAMP
  PSP->>PSP: provera STAN-a, PENDING u SUCCESS (drugi isti callback se ignoriše)
  PSP-)P: asinhroni webhook (HMAC), outbox: ponavljanje 10 s, 20 s, 40 s, ... do 8 pokušaja
  P->>P: WAITING_FOR_PAYMENT u ACTIVE, početak i kraj parkiranja
  B-->>K: "Plaćanje je uspešno", povratak na PSP posle 5 s
  K->>PSP: GET /checkout/return/card?paymentId
  PSP-->>K: redirect na SUCCESS_URL?merchantOrderId, paymentId, status
  K->>P: GET /payment/result?merchantOrderId
  P->>PSP: GET /api/v1/payments?merchantOrderId (status se proverava, ne veruje se URL-u)
  P-->>K: aktivna parking sesija i vreme isteka
```

## Dijagram sekvenci: greške i oporavak kod kartice

Šta se dešava posle slanja forme kada nešto pođe naopako, i kako PSP sam dolazi do ishoda kada obaveštenje banke ne stigne.

```mermaid
sequenceDiagram
  actor K as Kupac
  participant B as Acquirer banka
  participant PSP as PSP Core
  participant P as Parking Service
  K->>B: POST /pay/id (podaci o kartici)
  alt Neispravan format: Luhn, MM/YY, istekla kartica, CVV
    B-->>K: ista forma sa greškama, PAN i CVV se ne vraćaju, pokušaj nije potrošen
  else Forma je istekla ili je već iskorišćena (claim vraća 0)
    B-->>K: "Link za plaćanje je istekao ili je već iskorišćen"
  else Pogrešni podaci kartice ili nedovoljno sredstava
    B->>B: PROCESSING u FAILED, kupcu se ne kaže koji podatak nije tačan
    B->>PSP: callback FAILED
    PSP-)P: webhook FAILED, sesija PAYMENT_FAILED
    B-->>K: "Plaćanje je odbijeno", povratak na FAILED_URL
  else Neočekivana greška u banci
    B->>B: PROCESSING u ERROR
    B->>PSP: callback ERROR
    B-->>K: povratak na ERROR_URL
  end
  opt Callback banke nije stigao do PSP-a
    Note over PSP: rekoncilijacija na 30 s (zakazani posao) ili povratak kupca na PSP
    PSP->>B: POST /api/acquirer/payments/status (HMAC) MERCHANT_ID + STAN + PSP_TIMESTAMP
    B-->>PSP: status, GLOBAL_TRANSACTION_ID
    PSP->>PSP: upis ishoda, isti kod kao za callback
    PSP-->>K: (ako se kupac vratio) redirect prodavcu ili "plaćanje se obrađuje" uz automatsko osvežavanje
  end
  opt Kupac nije uradio ništa ili je zatvorio tab banke
    Note over B: odlučuje najdalji sistem: banka; PSP i parking ne zatvaraju plaćanje koje bi još moglo da prođe
    B->>B: zakazani posao (30 s): istekla neiskorišćena forma postaje EXPIRED
    B->>PSP: callback EXPIRED (HMAC), PSP upisuje FAILED
    PSP-)P: webhook FAILED, sesija PAYMENT_FAILED, vozilo je slobodno
  end
  opt Webhook prema parkingu nije uspeo
    PSP-)P: outbox ponavlja webhook sa sve dužim razmakom (webhook_status PENDING, pa SENT ili FAILED)
    P->>PSP: parking na 30 s sam pita GET /api/v1/payments?merchantOrderId za naloge koji čekaju uplatu
    P->>P: upis statusa i GLOBAL_TRANSACTION_ID (idempotentno, zaključan red)
  end
```

## Dijagram sekvenci: plaćanje IPS QR kodom

Do izbora načina plaćanja tok je isti kao kod kartice. Razlikuje se korak 4: umesto forme banka prikazuje NBS IPS QR kod, a plaćanje potvrđuje kupac u mobilnoj aplikaciji.

```mermaid
sequenceDiagram
  actor K as Kupac (browser)
  participant PSP as PSP Core
  participant B as Acquirer banka
  participant M as Mobilno bankarstvo
  participant P as Parking Service
  K->>PSP: POST /checkout/id, method=QR
  PSP->>B: POST /api/acquirer/payments/qr (HMAC)
  B-->>PSP: PAYMENT_ID, PAYMENT_URL (/pay/qr/id)
  PSP-->>K: redirect
  K->>B: GET /pay/qr/id
  B-->>K: IPS QR nalog, iznos preračunat u RSD po kursu banke
  M->>B: prijava kupca
  M->>B: POST /api/mobile/qr/validate (sadržaj QR koda)
  B-->>M: primalac, račun, iznos
  M->>B: POST /api/mobile/qr/pay (kupac potvrđuje i bira svoj dinarski račun)
  B->>B: zaduženje računa kupca, odobrenje računa prodavca, SUCCESS
  B->>PSP: callback method=QR (HMAC)
  PSP-)P: webhook SUCCESS, sesija ACTIVE
  loop dok je nalog u obradi
    K->>B: GET /pay/qr/id/status
  end
  K->>PSP: GET /checkout/return/qr, PSP proverava status i preusmerava prodavcu
```

## Dijagram sekvenci: plaćanje kriptovalutom

Kupac plaća test ETH-om na mreži Sepolia, direktno na novčanik prodavca. PSP samo čita mrežu: nema privatni ključ i ne može da pomera novac.

```mermaid
sequenceDiagram
  actor K as Kupac (browser)
  participant M as MetaMask
  participant PSP as PSP Core
  participant C as Coinbase API
  participant E as Ethereum Sepolia
  participant P as Parking Service
  K->>PSP: POST /checkout/id, method=CRYPTO
  PSP->>C: trenutni kurs ETH u valuti naloga
  PSP->>E: broj poslednjeg bloka
  PSP->>PSP: jedinstven iznos u wei, kurs i novčanik se zaključavaju
  PSP-->>K: stranica sa iznosom, adresom i QR kodom
  K->>M: "Plati preko MetaMask-a"
  M->>E: potpisana transakcija
  loop na 5 s
    PSP->>E: blokovi sa bar 3 potvrde, redom
  end
  PSP->>PSP: isti primalac i tačan iznos, transakcija uspela: CONFIRMED, tx_hash
  PSP-)P: webhook SUCCESS, GLOBAL_TRANSACTION_ID = tx_hash
  P->>P: sesija ACTIVE
  K->>PSP: GET /checkout/return/crypto, redirect na SUCCESS_URL
```

- **Kako se uplata povezuje sa nalogom:** prenos ETH-a ne nosi broj naloga. Zato PSP ceni dodaje nasumičan, novčano zanemarljiv ostatak (poslednjih 8 od 18 decimala), pa je iznos jedinstven za novčanik.
- **Ne veruje se browseru:** hash koji MetaMask vrati služi samo za prikaz. Ishod određuje ono što je upisano na mreži.
- **Potvrde:** čitaju se samo blokovi sa bar 3 potvrde, da privremena grana mreže ne bi aktivirala parking.
- **Istek:** plaćanje ističe kada vreme bloka pređe rok za više od 2 min, a ne po satu PSP-a. Dok mreža nije dostupna, ništa se ne proglašava neuspelim.

| Specijalni slučaj | Ponašanje kod kripto plaćanja |
|---|---|
| 1. Promena iznosa | Uplata drugačijeg iznosa, makar za 1 wei, ne aktivira parking. |
| 2. Nedostupni servisi | Sledeći blok za pregled je u bazi, pa PSP posle pada nastavlja gde je stao. Ako jedan čvor ne radi, koristi se drugi. Bez svežeg kursa plaćanje se ne pokreće. |
| 5. Kašnjenje potvrde | Uplata se nalazi i kada kupac zatvori stranicu. |
| 8. Konkurentno plaćanje | Istovremene uplate na isti novčanik razlikuju se po iznosu. Dvostruko trošenje sa istog računa sprečava sama mreža. |

Ograničenje: pogrešan iznos, druga uplata za isti nalog i uplata posle roka ostaju u novčaniku prodavca i vraćaju se ručno.

## Specijalni slučajevi 2, 5 i 8

### 2. Jedan ili više servisa nisu dostupni

Pravilo: servis koji ne zna ishod nikad ga ne nagađa, nego pita sledeći servis u lancu (parking → PSP → banka). Svi pozivi između servisa imaju rok (povezivanje 3 s, odgovor 5 s, parking 10 s).

| Šta nije dostupno | Šta se dešava | Ko rešava |
|---|---|---|
| PSP, u trenutku kupovine | Nalog ostaje `WAITING_FOR_PAYMENT`, a „Plati” ga ponovo pokreće. Ako PSP po povratku ne zna za nalog stariji od 2 min, nalog se zatvara i vozilo je slobodno. | Parking, provera na 30 s |
| PSP, dok kupac plaća u banci | Callback banke propada, a PSP po povratku sam pita banku (`MERCHANT_ID` + `STAN` + `PSP_TIMESTAMP`). | PSP, rekoncilijacija na 30 s |
| Banka, pri izboru načina plaćanja | Transakcija dobija `ERROR`. Kupac nije dobio formu, pa novac nije mogao da bude naplaćen. | PSP |
| Banka padne usred obrade | Plaćanje ostaje u `PROCESSING`. Posle 60 s banka ga zatvara kao `ERROR` i javlja PSP-u. Rezervacija i `SUCCESS` se upisuju u istoj transakciji baze, pa `PROCESSING` znači da novac nije rezervisan. | Banka, zakazani posao na 30 s |
| Parking | Webhook se ponavlja iz outbox-a (do 8 puta), a parking po povratku i sam proverava status. | PSP i parking |

### 5. Kašnjenje potvrde

Redirect kupca ne aktivira sesiju. Ishod stiže na tri načina: webhook-om, proverom na 30 s ili proverom kada kupac otvori stranicu rezultata (osvežava se na 5 s dok se čeka). Sva tri upisuju ishod istim kodom, pod zaključanim redom, pa se primenjuje samo prvi.

- Dok potvrda ne stigne, nalog čeka. Nedostupan PSP nije razlog da se zatvori.
- Parking počinje od trenutka potvrde, pa kupac zbog kašnjenja ne gubi plaćeno vreme.

```mermaid
sequenceDiagram
  actor K as Kupac
  participant P as Parking Service
  participant PSP as PSP Core
  participant B as Acquirer banka
  K->>B: plaćanje, zatim zatvara browser
  B->>B: SUCCESS, sredstva rezervisana
  B--xPSP: callback (PSP ne radi)
  loop na 30 s
    P--xPSP: provera statusa (PSP ne radi), nalog i dalje čeka
  end
  Note over PSP: PSP ponovo radi
  PSP->>B: status po MERCHANT_ID + STAN + PSP_TIMESTAMP
  B-->>PSP: SUCCESS, GLOBAL_TRANSACTION_ID
  PSP--xP: webhook (ne stiže)
  P->>PSP: GET /api/v1/payments?merchantOrderId
  PSP-->>P: SUCCESS
  P->>P: sesija ACTIVE, početak = vreme potvrde
```

### 8. Konkurentno plaćanje na isti ili sa istog računa

- **Sa istog računa:** stanje se proverava i umanjuje jednim upitom: `UPDATE ... SET available_balance = available_balance - :iznos WHERE id = :id AND available_balance >= :iznos`. PostgreSQL zaključava red, pa sledeće plaćanje vidi već umanjeno stanje. Ako novca nema, upit menja 0 redova i plaćanje se odbija. Dodatna zaštita je `CHECK (available_balance >= 0)`.
- **Na isti račun:** kod QR plaćanja prodavcu se dodaje iznos takođe jednim upitom (`available_balance + :iznos`), pa se nijedna uplata ne gubi. Zaduženje i odobrenje su u istoj transakciji baze. Kod kartice se sredstva samo rezervišu kod kupca, jer clearing i settlement nisu deo zadatka.
- **Ista forma ili QR kod:** prelaz `CREATED → PROCESSING` uspeva samo jednom. I istek forme je `UPDATE` sa uslovom na status, pa ne može da pregazi plaćanje koje je u toku.

Zašto ne optimističko zaključavanje: kod mnogo plaćanja sa istog računa većina bi pala na proveri verzije i morala da se ponavlja. Ovde plaćanja kratko čekaju jedno drugo i svako dobija ishod iz prvog pokušaja.

Dokaz je `ConcurrentPaymentTest` (pravi PostgreSQL preko Testcontainers-a, potreban Docker): od 40 istovremenih plaćanja od 100 RSD sa računa na kome je 500 RSD uspe tačno 5.

## Životni ciklus statusa

Svaki servis vodi svoj status. Konačni statusi se ne menjaju: kada je transakcija jednom SUCCESS ili FAILED, ponovljeno obaveštenje više ne može da je promeni.

### PSP transakcija

```mermaid
stateDiagram-v2
  [*] --> CREATED: init prodavca
  CREATED --> PENDING: izabran način
  CREATED --> EXPIRED: 15 min bez izbora (zakazani posao)
  PENDING --> SUCCESS
  PENDING --> FAILED
  PENDING --> ERROR
```

### Forma u banci (PaymentSession)

```mermaid
stateDiagram-v2
  [*] --> CREATED: PSP traži formu
  CREATED --> PROCESSING: claim
  CREATED --> EXPIRED: rok (najviše 10 min), banka javlja PSP-u
  PROCESSING --> SUCCESS: rezervisano
  PROCESSING --> FAILED: odbijeno
  PROCESSING --> ERROR: greška
```

### Parking sesija

```mermaid
stateDiagram-v2
  [*] --> WAITING_FOR_PAYMENT
  WAITING_FOR_PAYMENT --> ACTIVE: PSP SUCCESS
  WAITING_FOR_PAYMENT --> PAYMENT_FAILED: FAILED, ERROR, EXPIRED
  ACTIVE --> EXPIRED: prošao kraj
```

## Model podataka

Tri odvojene PostgreSQL baze, šema se pravi Flyway migracijama. Između baza nema stranih ključeva; vezu drže identifikatori iz tabele ispod.

### PSP (`psp`)

```mermaid
erDiagram
  MERCHANT ||--o{ MERCHANT_SUBSCRIPTION : "pretplaćen"
  PAYMENT_METHOD ||--o{ MERCHANT_SUBSCRIPTION : "metoda"
  MERCHANT ||--o{ PAYMENT_TRANSACTION : "ima"
  PAYMENT_TRANSACTION ||--o| CRYPTO_PAYMENT : "kripto deo"
  CRYPTO_PAYMENT {
    uuid transaction_id PK "FK"
    string wallet_address "UK sa amount_wei"
    numeric amount_wei
    numeric rate
    string status "WAITING, CONFIRMED, EXPIRED"
    bigint next_block
    string tx_hash UK
    string payer_address
  }
  MERCHANT {
    uuid id PK
    string merchant_id UK "MERCHANT_ID, tabela 1"
    string name
    string api_key_hash "SHA-256, ključ se ne čuva"
    string success_url
    string failed_url
    string error_url
    string webhook_url
    string acquirer_merchant_id "MERCHANT_ID, tabela 2"
    string crypto_wallet_address "javna Ethereum adresa"
    string keycloak_user_id UK
    boolean active
  }
  PAYMENT_METHOD {
    bigint id PK
    string code UK "CARD, QR, PAYPAL, CRYPTO"
    string name
    boolean enabled
  }
  MERCHANT_SUBSCRIPTION {
    bigint id PK
    uuid merchant_id FK
    bigint payment_method_id FK
    boolean active
  }
  PAYMENT_TRANSACTION {
    uuid id PK "paymentId"
    uuid merchant_id FK
    string merchant_order_id "UK sa merchant_id"
    timestamptz merchant_timestamp
    numeric amount
    string currency
    string status
    string payment_method
    string stan "6 cifara, sekvenca"
    timestamptz psp_timestamp
    string external_payment_id "PAYMENT_ID banke"
    string global_transaction_id
    timestamptz acquirer_timestamp
    timestamptz expires_at
    bigint version "optimističko zaključavanje"
    string webhook_status "outbox: NONE, PENDING, SENT, FAILED"
    int webhook_attempts
    timestamptz webhook_next_attempt_at
  }
```

### Banka (`bank`)

```mermaid
erDiagram
  BANK_ACCOUNT ||--o{ BANK_CARD : "ima"
  BANK_ACCOUNT ||--o{ ACQUIRER_MERCHANT : "račun prodavca"
  BANK_MOBILE_USER ||--o{ BANK_ACCOUNT : "vlasnik (više računa)"
  ACQUIRER_MERCHANT ||--o{ PAYMENT_SESSION : "prima"
  BANK_ACCOUNT ||--o{ PAYMENT_SESSION : "platilac"
  BANK_ACCOUNT {
    bigint id PK
    string account_number UK
    string owner_name
    string currency
    numeric available_balance "CHECK veće ili jednako 0"
    numeric reserved_balance
    bigint mobile_user_id FK "null za račune prodavaca"
  }
  BANK_CARD {
    bigint id PK
    string pan_hmac UK "HMAC-SHA256, ne PAN"
    string pan_last4
    string brand "VISA, MASTERCARD"
    string holder_name
    smallint expiry_month
    smallint expiry_year
    string cvv_hmac
    bigint account_id FK
  }
  ACQUIRER_MERCHANT {
    bigint id PK
    string merchant_id UK "ACQ-1001"
    string name
    bigint account_id FK
    string psp_id "PSP koji zastupa prodavca"
  }
  PAYMENT_SESSION {
    uuid id PK "PAYMENT_ID"
    bigint merchant_id FK
    numeric amount
    string currency
    string stan "UK sa merchant i psp_timestamp"
    timestamptz psp_timestamp
    string status
    string payment_method "CARD ili QR"
    timestamptz expires_at
    bigint payer_account_id FK
    string card_last4
    numeric debited_amount
    string failure_reason
    string global_transaction_id UK
    string qr_reference UK
  }
  BANK_MOBILE_USER {
    bigint id PK
    string username UK
    string password_hash "BCrypt"
  }
```

### Parking (`parking`)

```mermaid
erDiagram
  PARKING_ACCOUNTS ||--o{ PARKING_VEHICLES : "ima"
  PARKING_ACCOUNTS ||--o{ PARKING_SESSIONS : "kupuje"
  PARKING_VEHICLES ||--o{ PARKING_SESSIONS : "parkirano"
  PARKING_ZONES ||--o{ PARKING_SESSIONS : "u zoni"
  PARKING_ACCOUNTS {
    uuid id PK
    string email UK
    string password_hash
  }
  PARKING_VEHICLES {
    uuid id PK
    uuid account_id FK
    string license_plate "UK sa account_id"
  }
  PARKING_ZONES {
    string code PK
    string name
    numeric hourly_rate
    int max_duration_minutes
    boolean active
  }
  PARKING_SESSIONS {
    uuid id PK
    string merchant_order_id UK
    uuid psp_payment_id
    int duration_minutes
    numeric amount
    string currency "RSD"
    string status
    timestamptz started_at
    timestamptz expires_at
    string global_transaction_id "od PSP-a"
  }
```

### Kako se identifikatori povezuju između servisa

| Identifikator | Ko ga pravi | Gde se čuva | Čemu služi |
|---|---|---|---|
| `merchantOrderId` (PARK-uuid) | Parking | parking_sessions, payment_transaction | MERCHANT_ORDER_ID. Jedinstven po prodavcu, pa ponovljen init vraća istu transakciju. |
| `paymentId` | PSP | payment_transaction.id, parking_sessions.psp_payment_id | Adresa stranice za izbor načina plaćanja i upit statusa. |
| `STAN` + `PSP_TIMESTAMP` | PSP | payment_transaction, payment_session | Uz MERCHANT_ID banke jednoznačno određuju transakciju, pa PSP može da pita banku za status i kada nije dobio odgovor. |
| `PAYMENT_ID` | Banka | payment_session.id, payment_transaction.external_payment_id | Jedna forma za jednu transakciju; banka po njemu vraća kupca na PSP. |
| `GLOBAL_TRANSACTION_ID` | Banka | payment_session, payment_transaction | Dokaz uspešne rezervacije; prodavac ga dobija kroz webhook i status API. |
| Hash kripto transakcije | Ethereum mreža | crypto_payment.tx_hash, a kao `GLOBAL_TRANSACTION_ID` i u payment_transaction i parking_sessions | Dokaz uplate koji svako može da proveri na Etherscan-u. |
| `MERCHANT_ID` (tabela 1) i `ACQ-…` (tabela 2) | PSP / banka | merchant.merchant_id, merchant.acquirer_merchant_id | Dva različita ID-ja, kako specifikacija traži: jedan za prodavca prema PSP-u, drugi za PSP prema banci. |

## Razmena podataka iz tabela 1 i 2

Specifikacija traži procenu šta se šalje uz svaki zahtev, a šta PSP čuva za klijenta. Uz zahtev ide samo ono što se menja od kupovine do kupovine.

| Parametar | Kako se prenosi | Zašto |
|---|---|---|
| MERCHANT_ID, API_KEY | Zaglavlja `X-Merchant-Id`, `X-Api-Key` uz svaki zahtev | Autentifikacija. PSP čuva samo SHA-256 hash ključa i poredi ga u konstantnom vremenu. |
| AMOUNT, CURRENCY, MERCHANT_ORDER_ID, MERCHANT_TIMESTAMP | Telo zahteva | Razlikuju se za svaku kupovinu. Timestamp koji odstupa više od 15 minuta se odbija. |
| SUCCESS_URL, FAILED_URL, ERROR_URL, webhook URL | Podešeni jednom, u PSP Dashboard-u | Ne menjaju se po kupovini. Napadač koji izmeni zahtev ne može da preusmeri kupca na svoj sajt. |
| MERCHANT_ID banke (tabela 2) | PSP ga čuva uz klijenta (`acquirer_merchant_id`) | Prodavac ga ne zna i ne šalje. |
| STAN, PSP_TIMESTAMP | PSP ih generiše pri izboru načina plaćanja | Praćenje transakcije između PSP-a i banke. |

**Valute.** PSP prihvata RSD, EUR i USD (podešavanje `psp.payment.currencies`). Banka preračunava iznos po srednjem kursu sa današnje kursne liste NBS (osvežava se na sat vremena; ako API nije dostupan, koristi se poslednji preuzeti kurs, pa kurs iz podešavanja). Kurs i iznos u RSD zaključavaju se kada se nalog kreira, pa se IPS QR kod ne menja dok kupac plaća.
