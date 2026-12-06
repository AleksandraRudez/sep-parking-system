# Acquirer mobilno bankarstvo

Demo React PWA za lokalno testiranje NBS IPS QR plaćanja. Omogućava prijavu test korisnika, skeniranje QR koda kamerom, učitavanje slike ili lepljenje kopirane slike/teksta, pregled naloga i eksplicitnu potvrdu plaćanja.

## Pokretanje

Pokrenuti `bank-service`, zatim iz ovog foldera:

```powershell
npm install
npm run dev
```

Otvoriti http://localhost:5174. Vite prosleđuje `/api` zahteve bankarskom servisu na portu 8090. Kamera radi na `localhost` ili drugom HTTPS origin-u. Na istom računaru možete učitati screenshot QR koda, kopirati sliku i nalepiti je pomoću `Ctrl+V`, ili nalepiti tekst QR naloga.

Test nalozi i koraci za kompletno parking plaćanje opisani su u glavnom [README-u](../README.md#plaćanje-nbs-ips-qr-kodom).
