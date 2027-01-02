# Kako testirati plaćanje kriptovalutom

Plaća se test ETH-om na mreži **Sepolia**. Test ETH nema stvarnu vrednost, pa ništa ne košta. Priprema traje oko 15 minuta i radi se samo jednom.

> **Tajnu frazu (12 reči) i privatni ključ iz MetaMask-a ne šaljite nikome i ne upisujte nigde u projekat.** Za testiranje je potrebna samo javna adresa (počinje sa `0x`). Napravite nov novčanik samo za ovo.

## 1. Priprema MetaMask-a

1. Instalirajte MetaMask ekstenziju sa https://metamask.io u Chrome ili Edge **na računaru**. U istom browseru ćete otvarati parking.
2. Napravite nov novčanik i u njemu dva naloga: **Kupac** i **Prodavac**.
3. Kopirajte adresu naloga **Kupac** i zatražite test ETH na jednom od ovih sajtova:
   - https://cloud.google.com/application/web3/faucet/ethereum/sepolia (traži Google nalog)
   - https://sepolia-faucet.pk910.de (ETH se „rudari” u browseru)
   - ili zamolite kolegu koji već ima Sepolia ETH da vam pošalje 0,005 ETH
4. Proverite da li je stiglo: otvorite https://sepolia.etherscan.io i u pretragu nalepite adresu.

MetaMask može da prikazuje **$0.00** iako je ETH stigao, jer podrazumevano ne prikazuje testne mreže. Merodavno je ono što piše na Etherscan-u. Prodavcu ETH nije potreban.

## 2. Pokretanje projekta

1. Preuzmite granu:
   ```
   git fetch
   git checkout feature/oss258
   git pull
   ```
2. Pokrenite PostgreSQL, Keycloak, PSP Core, PSP Dashboard i Parking Service, kako je opisano u [README.md](../README.md). Ako su već radili, restartujte PSP Core i Parking Service.

Nema novih vrednosti za `.env`, a baze se same dopunjuju pri pokretanju. Banka nije potrebna za kripto plaćanje. Potreban je internet.

## 3. Podešavanje u PSP Dashboard-u

1. Otvorite http://localhost:5173 i prijavite se kao `superadmin` (lozinka je `PSP_SUPERADMIN_PASSWORD` iz `infra/.env`).
2. U redu parking klijenta, u koloni **Kripto novčanik**, kliknite **Poveži**, nalepite adresu naloga **Prodavac** i sačuvajte.
3. Odjavite se, prijavite se kao **parking klijent** (njegov email) i aktivirajte **Kriptovaluta**.

Ako parking klijenta još nemate, prvo ga registrujte prema [parking-service/README.md](../parking-service/README.md).

## 4. Osnovni test: uspešna kupovina

1. U MetaMask-u izaberite nalog **Kupac**.
2. Otvorite http://localhost:8071, prijavite se ili napravite nalog.
3. Unesite registraciju, izaberite **zonu C** i **60 minuta** i krenite na plaćanje.
4. Izaberite **Kriptovaluta**. Prikazuju se iznos (oko 0,00024 ETH), kurs, QR kod i preostalo vreme.
5. Kliknite **Plati preko MetaMask-a** i potvrdite povezivanje, prelazak na Sepoliju i transakciju. Pre potvrde proverite da piše **Sepolia** i da je primalac adresa prodavca.
6. Sačekajte oko minut, bez zatvaranja stranice.

**Očekivano:** stranica se sama vraća na parking, sesija je **Aktivna**, a kao ID transakcije je upisan hash koji počinje sa `0x`. Isti hash može da se pronađe na Etherscan-u.

## 5. Dodatni testovi

Za svaki test koristite drugu registraciju, jer jedno vozilo može da ima samo jednu aktivnu ili nezavršenu sesiju.

| Test | Šta uraditi | Očekivano |
|---|---|---|
| Otkazivanje | U MetaMask-u kliknuti **Reject** | Poruka da je plaćanje otkazano; može da se pokuša ponovo |
| Zatvoren tab | Potvrditi transakciju i odmah zatvoriti stranicu; posle minut otvoriti parking | Sesija je **Aktivna** |
| PSP ne radi | Otvoriti stranicu sa iznosom, ugasiti PSP Core, platiti, pa ponovo pokrenuti PSP Core | Sesija postaje **Aktivna** kad se PSP vrati |
| Parking ne radi | Otvoriti stranicu sa iznosom, ugasiti Parking Service, platiti, pa ga ponovo pokrenuti | Sesija postaje **Aktivna** kad se parking vrati |
| Pogrešan iznos | Ručno poslati sa Kupca na adresu prodavca iznos malo manji od prikazanog | Sesija se **ne** aktivira |
| Istek roka | Otvoriti stranicu i ne platiti oko 20 minuta | Status **Plaćanje nije uspelo**, vozilo je slobodno |

Kod testova sa gašenjem servisa sačekajte do 2 minuta posle ponovnog pokretanja.

**Platite samo jednom po nalogu.** Pogrešan iznos, druga uplata i uplata posle roka ostaju kod prodavca i ne vraćaju se automatski.

## 6. Ako nešto ne radi

| Problem | Rešenje |
|---|---|
| Nema opcije **Kriptovaluta** | Način plaćanja nije aktiviran (korak 3.3) ili je pokrenut stari PSP Core |
| Posle izbora Kriptovalute odmah stiže greška | Nije upisan novčanik prodavca (korak 3.2) ili nema interneta. Pokrenite **novu** kupovinu kad ispravite |
| „MetaMask nije pronađen” | Parking je otvoren u browseru bez ekstenzije |
| Prozor MetaMask-a ne iskače | Kliknite na ikonicu MetaMask-a; zahtev često čeka tamo |
| „Insufficient funds” | Izabran je pogrešan nalog ili mreža; treba **Kupac** na **Sepoliji** |
| Uplata je poslata, a sesija čeka | Pogledajte transakciju na Etherscan-u. Kad uspe, potrebne su 3 potvrde (oko pola minuta). Ne plaćajte ponovo |
| PSP ili parking se ne pokreće, greška pominje **Flyway** | Dve grane imaju migraciju sa istim brojem. Kripto koristi `V7` u PSP-u i `V6` u parkingu |

Kada prijavljujete problem, pošaljite hash transakcije, broj naloga (`PARK-...`) i poslednjih 20-ak redova iz terminala PSP Core-a.

Kako plaćanje radi iznutra opisano je u [dizajn-sistema.md](dizajn-sistema.md), u delu „Dijagram sekvenci: plaćanje kriptovalutom”.
