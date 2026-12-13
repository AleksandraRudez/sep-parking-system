package rs.sep.bank.payment;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import rs.sep.bank.account.Account;
import rs.sep.bank.account.AccountRepository;
import rs.sep.bank.common.BankException;
import rs.sep.bank.config.BankProperties;
import rs.sep.bank.exchange.ExchangeRateService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class QrPaymentService {

    private final PaymentSessionRepository sessions;
    private final AccountRepository accounts;
    private final ExchangeRateService exchange;
    private final IpsQrCodeService qrCodes;
    private final PspNotifier pspNotifier;
    private final BankProperties props;
    private final TransactionTemplate tx;
    private final Clock clock;

    public QrPaymentService(PaymentSessionRepository sessions, AccountRepository accounts, ExchangeRateService exchange,
                           IpsQrCodeService qrCodes, PspNotifier pspNotifier, BankProperties props,
                           TransactionTemplate tx, Clock clock) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.exchange = exchange;
        this.qrCodes = qrCodes;
        this.pspNotifier = pspNotifier;
        this.props = props;
        this.tx = tx;
        this.clock = clock;
    }

    public String paymentUrl(PaymentSession session) {
        return props.publicUrl() + "/pay/qr/" + session.getId();
    }

    public Optional<QrPage> page(UUID id) {
        PaymentSession session = sessions.findWithMerchantAndAccount(id)
                .orElseThrow(() -> new BankException(NOT_FOUND, "Placanje ne postoji"));
        expireIfNecessary(session);
        if (!session.isUsable(clock.instant())) {
            return Optional.empty();
        }
        IpsQrCodeService.QrCode qr = qrCodes.create(session);
        return Optional.of(new QrPage(session.getId(), session.getMerchant().getName(), qr.amountRsd(),
                qr.recipientName(), qr.accountNumber(), qr.payload(), qrCodes.imageDataUri(qr.payload()),
                props.mobileAppUrl(), session.getExpiresAt(), session.getAmount(), session.getCurrency(),
                session.getRateToRsd()));
    }

    public QrPreview preview(String payload) {
        IpsQrCodeService.ParsedPayload parsed = qrCodes.parse(payload);
        PaymentSession session = sessions.findWithMerchantAndAccountByQrReference(parsed.reference())
                .orElseThrow(() -> new BankException(HttpStatus.BAD_REQUEST, "QR kod nije izdat za ovo placanje"));
        IpsQrCodeService.QrCode expected = qrCodes.create(session);
        if (!expected.payload().equals(payload)) {
            throw new BankException(HttpStatus.BAD_REQUEST, "Podaci QR koda ne odgovaraju nalogu za placanje");
        }
        expireIfNecessary(session);
        if (!session.isUsable(clock.instant())) {
            throw new BankException(CONFLICT, "QR nalog je istekao ili je vec iskoriscen");
        }
        return new QrPreview(session.getId(), session.getMerchant().getName(), parsed.accountNumber(),
                parsed.recipientName(), parsed.amountRsd(), "RSD", session.getExpiresAt());
    }

    /**
     * @param userId     prijavljeni korisnik mobilnog bankarstva
     * @param accountId  njegov racun sa kog placa; null znaci prvi dinarski racun
     */
    public QrPaymentResponse pay(String payload, Long userId, Long accountId) {
        Long payerAccountId = payerAccount(userId, accountId).getId();
        QrPreview preview = preview(payload);
        PaymentSession lockedSession = sessions.findById(preview.paymentId())
                .orElseThrow(() -> new BankException(HttpStatus.BAD_REQUEST, "QR nalog nije pronadjen"));
        if (lockedSession.getAmountRsd() == null
                || preview.amountRsd().compareTo(lockedSession.getAmountRsd()) != 0) {
            throw new BankException(HttpStatus.BAD_REQUEST, "Iznos QR koda ne odgovara zakljucanom iznosu");
        }
        Instant now = clock.instant();
        PaymentSession outcome = tx.execute(status -> {
            if (sessions.claim(preview.paymentId(), now) == 0) {
                throw new BankException(CONFLICT, "QR nalog je istekao ili je vec iskoriscen");
            }
            PaymentSession session = sessions.findWithMerchantAndAccountByQrReference(
                    qrCodes.parse(payload).reference()).orElseThrow();
            Account payer = accounts.findById(payerAccountId)
                    .orElseThrow(() -> new BankException(HttpStatus.UNAUTHORIZED, "Korisnicki racun ne postoji"));
            Account recipient = session.getMerchant().getAccount();
            if (payer.getId().equals(recipient.getId())) {
                throw new BankException(HttpStatus.BAD_REQUEST, "Racun primaoca ne moze da plati sam sebi");
            }
            BigDecimal amountRsd = preview.amountRsd();
            BigDecimal debitAmount = exchange.convert(amountRsd, "RSD", payer.getCurrency())
                    .setScale(2, RoundingMode.HALF_UP);
            if (accounts.debit(payer.getId(), debitAmount) == 0) {
                session.decline("Nedovoljno sredstava na racunu", null, now);
                return session;
            }
            if (accounts.credit(recipient.getId(), amountRsd) != 1) {
                throw new IllegalStateException("Racun primaoca nije pronadjen");
            }
            session.approveQr(payer, debitAmount, payer.getCurrency(), UUID.randomUUID().toString(), now);
            return session;
        });
        if (outcome == null) {
            throw new IllegalStateException("Obrada QR placanja nije vratila ishod");
        }
        pspNotifier.notifyOutcome(outcome, "QR");
        return new QrPaymentResponse(outcome.getStatus().name(), message(outcome));
    }

    /** IPS QR je dinarsko placanje (NBS), pa se placa samo sa dinarskog racuna prijavljenog korisnika. */
    private Account payerAccount(Long userId, Long accountId) {
        Account account;
        if (accountId == null) {
            account = accounts.findAllOfMobileUser(userId).stream()
                    .filter(a -> "RSD".equals(a.getCurrency()))
                    .findFirst()
                    .orElseThrow(() -> new BankException(HttpStatus.BAD_REQUEST, "Nemate dinarski racun"));
        } else {
            account = accounts.findByIdAndMobileUserId(accountId, userId)
                    .orElseThrow(() -> new BankException(HttpStatus.FORBIDDEN, "Racun ne pripada prijavljenom korisniku"));
        }
        if (!"RSD".equals(account.getCurrency())) {
            throw new BankException(HttpStatus.BAD_REQUEST, "IPS QR placanje je moguce samo sa dinarskog racuna");
        }
        return account;
    }

    public QrStatus status(UUID id) {
        PaymentSession session = sessions.findById(id)
                .orElseThrow(() -> new BankException(NOT_FOUND, "Placanje ne postoji"));
        expireIfNecessary(session);
        session = sessions.findById(id)
                .orElseThrow(() -> new BankException(NOT_FOUND, "Placanje ne postoji"));
        String returnUrl = session.getStatus() == PaymentSessionStatus.CREATED
                || session.getStatus() == PaymentSessionStatus.PROCESSING ? null : returnUrl(session.getId());
        return new QrStatus(session.getStatus().name(), returnUrl);
    }

    private void expireIfNecessary(PaymentSession session) {
        if (session.getStatus() == PaymentSessionStatus.CREATED && !clock.instant().isBefore(session.getExpiresAt())) {
            tx.executeWithoutResult(status -> sessions.findById(session.getId()).ifPresent(current -> {
                if (current.getStatus() == PaymentSessionStatus.CREATED
                        && !clock.instant().isBefore(current.getExpiresAt())) {
                    current.expire(clock.instant());
                }
            }));
        }
    }

    private String returnUrl(UUID paymentId) {
        return UriComponentsBuilder.fromUriString(props.psp().qrReturnUrl())
                .queryParam("paymentId", paymentId)
                .toUriString();
    }

    private static String message(PaymentSession session) {
        return switch (session.getStatus()) {
            case SUCCESS -> "IPS QR placanje je uspesno izvrseno.";
            case FAILED -> "Placanje nije izvrseno: " + session.getFailureReason() + ".";
            default -> "Doslo je do greske pri obradi placanja.";
        };
    }

    /**
     * @param originalAmount  iznos u valuti prodavca
     * @param rateToRsd       kurs po kome je iznos preracunat u RSD (null ako nije zakljucan)
     */
    public record QrPage(UUID paymentId, String merchantName, BigDecimal amountRsd, String recipientName,
                         String recipientAccount, String payload, String imageDataUri, String mobileAppUrl,
                         Instant expiresAt, BigDecimal originalAmount, String originalCurrency,
                         BigDecimal rateToRsd) {

        public boolean converted() {
            return !"RSD".equals(originalCurrency);
        }
    }

    public record QrPreview(UUID paymentId, String merchantName, String recipientAccount, String recipientName,
                            BigDecimal amountRsd, String currency, Instant expiresAt) {
    }

    public record QrPaymentResponse(String status, String message) {
    }

    public record QrStatus(String status, String returnUrl) {
    }
}
