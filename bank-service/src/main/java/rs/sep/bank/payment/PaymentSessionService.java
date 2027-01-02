package rs.sep.bank.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.card.Card;
import rs.sep.bank.card.CardBrand;
import rs.sep.bank.card.CardRepository;
import rs.sep.bank.card.CardSecrets;
import rs.sep.bank.card.CardValidation;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.exchange.ExchangeRateService;
import rs.sep.bank.merchant.AcquirerMerchant;
import rs.sep.bank.merchant.AcquirerMerchantRepository;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class PaymentSessionService {

    private static final Logger log = LoggerFactory.getLogger(PaymentSessionService.class);

    private final PaymentSessionRepository sessions;
    private final AcquirerMerchantRepository merchants;
    private final CardRepository cards;
    private final AccountRepository accounts;
    private final CardSecrets cardSecrets;
    private final ExchangeRateService exchange;
    private final PspNotifier pspNotifier;
    private final BankProperties props;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PaymentSessionService(PaymentSessionRepository sessions, AcquirerMerchantRepository merchants,
                                 CardRepository cards, AccountRepository accounts, CardSecrets cardSecrets,
                                 ExchangeRateService exchange, PspNotifier pspNotifier, BankProperties props,
                                 TransactionTemplate tx, Clock clock) {
        this.sessions = sessions;
        this.merchants = merchants;
        this.cards = cards;
        this.accounts = accounts;
        this.cardSecrets = cardSecrets;
        this.exchange = exchange;
        this.pspNotifier = pspNotifier;
        this.props = props;
        this.tx = tx;
        this.clock = clock;
    }

    /**
     * PSP trazi formu za placanje (koraci 2-3 u specifikaciji). Isti zahtev (MERCHANT_ID + STAN + PSP_TIMESTAMP)
     * vraca istu formu, pa ponovljen zahtev PSP-a ne pravi novu.
     *
     * @param pspId         PSP koji salje zahtev; mora da zastupa prodavca
     * @param pspExpiresAt  rok PSP transakcije; forma ne vazi duze od njega (null: samo rok banke)
     * @param method        CARD ili QR
     */
    @Transactional
    public PaymentSession create(String pspId, String merchantId, BigDecimal amount, String currency, String stan,
                                 Instant pspTimestamp, Instant pspExpiresAt, String method) {
        AcquirerMerchant merchant = representedMerchant(pspId, merchantId);
        if (!exchange.supports(currency)) {
            throw new BankException(BAD_REQUEST, "Valuta " + currency + " nije podrzana");
        }
        Optional<PaymentSession> existing = sessions.findByTrace(merchantId, stan, pspTimestamp);
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant now = clock.instant();
        // Forma vazi najvise payment-url-ttl (10 min), a krace ako PSP transakcija istice ranije
        Instant expiresAt = now.plus(props.paymentUrlTtl());
        if (pspExpiresAt != null) {
            if (!pspExpiresAt.isAfter(now)) {
                throw new BankException(BAD_REQUEST, "Rok transakcije je vec istekao");
            }
            if (pspExpiresAt.isBefore(expiresAt)) {
                expiresAt = pspExpiresAt;
            }
        }
        PaymentSession created = new PaymentSession(merchant, amount, currency, stan, pspTimestamp,
                now, expiresAt, method);
        created.lockExchangeRate(exchange.rateToRsd(currency));
        PaymentSession session = sessions.save(created);
        log.info("Kreirana forma za placanje {} (prodavac {}, STAN {}, kurs {} = {} RSD)", session.getId(),
                merchantId, stan, currency, session.getRateToRsd());
        return session;
    }

    public String paymentUrl(PaymentSession session) {
        return props.publicUrl() + "/pay/" + session.getId();
    }

    /** Forma za prikaz; prazno ako je istekla ili vec iskoriscena. */
    @Transactional(readOnly = true)
    public Optional<PaymentSession> usableSession(UUID id) {
        return sessions.findWithMerchant(id).filter(s -> s.isUsable(clock.instant()));
    }

    /**
     * Kupac salje podatke o kartici (koraci 4-5). Format se proverava pre zauzimanja forme, pa greska u
     * kucanju ne trosi jedini pokusaj placanja.
     */
    public PaymentResult pay(UUID id, CardForm form) {
        String pan = CardValidation.normalizePan(form.pan());
        Map<String, String> errors = validate(pan, form);
        if (!errors.isEmpty()) {
            return new PaymentResult.Invalid(errors);
        }
        Instant now = clock.instant();
        if (tx.execute(status -> sessions.claim(id, now)) == 0) {
            return new PaymentResult.Unavailable("Link za placanje je istekao ili je vec iskoriscen.");
        }

        PaymentSession session;
        try {
            session = tx.execute(status -> authorize(id, pan, form, now));
        } catch (RuntimeException e) {
            log.error("Greska pri obradi placanja {}", id, e);
            session = failIfProcessing(id, "Interna greska banke");
        }
        pspNotifier.notifyOutcome(session);
        return new PaymentResult.Processed(session.getStatus(), message(session), returnUrl(session));
    }

    /** Provera statusa po MERCHANT_ID + STAN + PSP_TIMESTAMP (kada PSP nije dobio obavestenje). */
    @Transactional
    public PaymentSession status(String pspId, String merchantId, String stan, Instant pspTimestamp) {
        representedMerchant(pspId, merchantId);
        PaymentSession session = sessions.findByTrace(merchantId, stan, pspTimestamp)
                .orElseThrow(() -> new BankException(NOT_FOUND, "Transakcija ne postoji"));
        Instant now = clock.instant();
        if (session.getStatus() == PaymentSessionStatus.CREATED && !now.isBefore(session.getExpiresAt())) {
            // UPDATE sa uslovom: istek ne sme da pregazi placanje koje je zavrseno u istom trenutku
            sessions.expireIfUnused(session.getId(), now);
            return sessions.findWithMerchant(session.getId()).orElseThrow();
        }
        return session;
    }

    /**
     * Zavrsava kao ERROR placanja koja su ostala u PROCESSING (banka je pala usred obrade). Rezervacija novca i
     * SUCCESS se upisuju u istoj transakciji baze, pa PROCESSING znaci da novac sigurno nije rezervisan.
     *
     * @return broj zatvorenih placanja
     */
    public int recoverStuck(Duration olderThan) {
        int recovered = 0;
        for (UUID id : sessions.findStuckIds(clock.instant().minus(olderThan))) {
            PaymentSession session = failIfProcessing(id, "Obrada placanja je prekinuta");
            if (session.getStatus() == PaymentSessionStatus.ERROR) {
                log.warn("Obrada placanja {} je bila prekinuta; zatvoreno kao ERROR bez naplate", id);
                pspNotifier.notifyOutcome(session, session.getPaymentMethod());
                recovered++;
            }
        }
        return recovered;
    }

    /** Ako je ishod u medjuvremenu vec upisan, ostaje takav kakav jeste. */
    private PaymentSession failIfProcessing(UUID id, String reason) {
        return tx.execute(status -> {
            PaymentSession session = sessions.findByIdForUpdate(id).orElseThrow();
            if (session.getStatus() == PaymentSessionStatus.PROCESSING) {
                session.fail(reason, clock.instant());
            }
            // Prodavac je potreban za obavestenje PSP-a, koje se salje posle transakcije
            return sessions.findWithMerchant(id).orElseThrow();
        });
    }

    /**
     * Zatvara forme koje kupac nije iskoristio dok su vazile i javlja PSP-u ishod EXPIRED, tako da PSP i
     * prodavac saznaju za odustajanje i kada se kupac nikad ne vrati na PSP.
     *
     * @return broj zatvorenih formi
     */
    public int expireAbandoned() {
        Instant now = clock.instant();
        int expired = 0;
        for (UUID id : sessions.findExpiredIds(now)) {
            Integer changed = tx.execute(status -> sessions.expireIfUnused(id, now));
            if (changed != null && changed == 1) {
                PaymentSession session = sessions.findWithMerchant(id).orElseThrow();
                log.info("Forma za placanje {} je istekla bez placanja, javlja se PSP-u", id);
                pspNotifier.notifyOutcome(session, session.getPaymentMethod());
                expired++;
            }
        }
        return expired;
    }

    private AcquirerMerchant representedMerchant(String pspId, String merchantId) {
        AcquirerMerchant merchant = merchants.findByMerchantId(merchantId)
                .orElseThrow(() -> new BankException(BAD_REQUEST, "Nepoznat MERCHANT_ID"));
        if (!merchant.isRepresentedBy(pspId)) {
            log.warn("PSP {} nije zastupnik prodavca {}", pspId, merchantId);
            throw new BankException(FORBIDDEN, "PSP ne zastupa ovog prodavca");
        }
        return merchant;
    }

    private PaymentSession authorize(UUID id, String pan, CardForm form, Instant now) {
        // Zakljucano do kraja transakcije: oporavak ne moze da zatvori placanje koje se upravo naplacuje
        sessions.findByIdForUpdate(id).orElseThrow();
        PaymentSession session = sessions.findWithMerchant(id).orElseThrow();
        if (session.getStatus() != PaymentSessionStatus.PROCESSING) {
            log.warn("Placanje {} je u medjuvremenu zatvoreno ({}), ne naplacuje se", id, session.getStatus());
            return session;
        }
        String last4 = pan.substring(pan.length() - 4);
        Optional<Card> card = cards.findByPanHmacForUpdate(cardSecrets.panHmac(pan));
        YearMonth expiry = CardValidation.parseExpiry(form.expiry()).orElseThrow();

        // Jedna forma dozvoljava samo jedan pokusaj, ali napadac koji zna PAN moze da otvori mnogo formi
        // (npr. vise narudzbina) i pogadja CVV/datum. Zato banka broji pogresne pokusaje po kartici.
        if (card.isPresent() && card.get().isBlocked(now)) {
            session.decline("Kartica je privremeno blokirana zbog vise neuspesnih pokusaja", last4, now);
            log.warn("Placanje {} odbijeno: kartica *{} je blokirana do {}", id, last4, card.get().getBlockedUntil());
            return session;
        }

        boolean cardDataMatches = card.isPresent()
                && card.get().getExpiry().equals(expiry)
                && cardSecrets.matches(card.get().getCvvHmac(), cardSecrets.cvvHmac(pan, form.cvv()))
                && card.get().getHolderName().equalsIgnoreCase(form.holderName().trim());
        if (!cardDataMatches) {
            if (card.isPresent() && card.get().registerFailedAttempt(now)) {
                log.warn("Kartica *{} blokirana do {} posle {} uzastopnih pogresnih pokusaja", last4,
                        card.get().getBlockedUntil(), Card.MAX_FAILED_ATTEMPTS);
            }
            // Kupcu se ne otkriva koji podatak nije tacan
            session.decline("Podaci o kartici nisu ispravni", last4, now);
            log.info("Placanje {} odbijeno: neispravni podaci o kartici *{}", id, last4);
            return session;
        }
        card.get().resetFailedAttempts();

        var account = card.get().getAccount();
        BigDecimal debit = exchange.convert(session.getAmount(), session.getCurrency(), account.getCurrency());
        if (accounts.reserve(account.getId(), debit) == 0) {
            session.decline("Nedovoljno sredstava na racunu", last4, now);
            log.info("Placanje {} odbijeno: nedovoljno sredstava (*{})", id, last4);
            return session;
        }
        session.approve(account, last4, debit, account.getCurrency(), UUID.randomUUID().toString(), now);
        log.info("Placanje {} odobreno, rezervisano {} {} (*{})", id, debit, account.getCurrency(), last4);
        return session;
    }

    private Map<String, String> validate(String pan, CardForm form) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (!CardValidation.isValidLuhn(pan)) {
            errors.put("pan", "Broj kartice nije ispravan");
        } else if (CardBrand.detect(pan).isEmpty()) {
            errors.put("pan", "Ova vrsta kartice nije podrzana");
        }
        if (form.holderName() == null || form.holderName().isBlank()) {
            errors.put("holderName", "Unesite ime vlasnika kartice");
        }
        Optional<YearMonth> expiry = CardValidation.parseExpiry(form.expiry());
        if (expiry.isEmpty()) {
            errors.put("expiry", "Datum mora biti u formatu MM/YY");
        } else if (CardValidation.isExpired(expiry.get(), YearMonth.now(clock.withZone(ZoneOffset.UTC)))) {
            errors.put("expiry", "Kartica je istekla");
        }
        if (!CardValidation.isValidCvv(form.cvv())) {
            errors.put("cvv", "Kontrolni broj mora imati 3 cifre");
        }
        return errors;
    }

    /**
     * Adresa za povratak na PSP i kada forma vise ne moze da se koristi (istekla je ili je iskoriscena).
     * PSP tada sam pita banku za ishod, pa kupac ne ostaje zaglavljen na stranici banke.
     */
    @Transactional(readOnly = true)
    public Optional<String> returnUrlFor(UUID id) {
        return sessions.existsById(id) ? Optional.of(returnUrl(id)) : Optional.empty();
    }

    private String returnUrl(PaymentSession session) {
        return returnUrl(session.getId());
    }

    private String returnUrl(UUID paymentId) {
        return UriComponentsBuilder.fromUriString(props.psp().returnUrl())
                .queryParam("paymentId", paymentId)
                .toUriString();
    }

    private static String message(PaymentSession session) {
        return switch (session.getStatus()) {
            case SUCCESS -> "Placanje je uspesno izvrseno.";
            case FAILED -> "Placanje je odbijeno: " + session.getFailureReason() + ".";
            default -> "Doslo je do greske pri obradi placanja.";
        };
    }
}
