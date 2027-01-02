package rs.sep.psp.plugin.crypto;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import rs.sep.psp.common.BusinessException;
import rs.sep.psp.payment.PaymentProperties;
import rs.sep.psp.payment.PaymentTransaction;
import rs.sep.psp.payment.TransactionStatus;
import rs.sep.psp.plugin.PaymentOutcome;
import rs.sep.psp.plugin.PaymentPlugin;
import rs.sep.psp.plugin.PaymentStart;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Optional;

import static org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY;

/**
 * Placanje kriptovalutom (ETH na testnoj mrezi Sepolia).
 * <p>
 * Obican prenos ETH-a ne nosi broj naloga, pa PSP svakom placanju daje jedinstven iznos: na preracunatu cenu dodaje
 * nasumican, novcano zanemarljiv ostatak. Po tacnom iznosu i novcaniku {@link CryptoPaymentWatcher} prepoznaje uplatu.
 */
@Component
public class CryptoPaymentPlugin implements PaymentPlugin {

    public static final String CODE = "CRYPTO";

    /** Cena se zaokruzuje na 10 decimala ETH-a, a preostalih 8 (od 18) su oznaka placanja. */
    private static final int PRICE_SCALE = 10;
    private static final int TAG_BOUND = 100_000_000;
    private static final int MAX_TAG_ATTEMPTS = 5;

    private final CryptoPaymentRepository payments;
    private final EthereumClient ethereum;
    private final EthRateService rates;
    private final PaymentProperties pspProps;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public CryptoPaymentPlugin(CryptoPaymentRepository payments, EthereumClient ethereum, EthRateService rates,
                               PaymentProperties pspProps, Clock clock) {
        this.payments = payments;
        this.ethereum = ethereum;
        this.rates = rates;
        this.pspProps = pspProps;
        this.clock = clock;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public PaymentStart start(PaymentTransaction tx) {
        String wallet = tx.getMerchant().getCryptoWalletAddress();
        if (wallet == null) {
            throw new BusinessException(UNPROCESSABLE_ENTITY, "Prodavac nema novcanik za placanje kriptovalutom");
        }
        BigDecimal rate = rates.rate(tx.getCurrency());
        long nextBlock = ethereum.latestBlockNumber() + 1;
        for (int attempt = 1; ; attempt++) {
            try {
                payments.saveAndFlush(new CryptoPayment(tx.getId(), wallet,
                        amountWei(tx.getAmount(), rate, 1 + random.nextInt(TAG_BOUND - 1)), rate, nextBlock,
                        tx.getExpiresAt(), clock.instant()));
                break;
            } catch (DataIntegrityViolationException e) {
                // Isti iznos za ovaj novcanik vec postoji; proba se sa drugom oznakom
                if (attempt == MAX_TAG_ATTEMPTS) {
                    throw e;
                }
            }
        }
        return new PaymentStart(tx.getId().toString(), pspProps.publicUrl() + "/checkout/crypto/" + tx.getId());
    }

    /**
     * Ishod utvrdjuje {@link CryptoPaymentWatcher} citanjem mreze; ovde se samo cita ono sto je upisao.
     * Ako kripto podaci ne postoje, PSP je pao pre nego sto je kupcu prikazao adresu i iznos, pa uplate ne moze ni da
     * bude. Takva transakcija se posle roka zatvara, da ne bi zauvek cekala.
     */
    @Override
    public Optional<PaymentOutcome> checkStatus(PaymentTransaction tx) {
        Optional<CryptoPayment> payment = payments.findById(tx.getId());
        if (payment.isEmpty() && clock.instant().isAfter(tx.getExpiresAt())) {
            return Optional.of(new PaymentOutcome(TransactionStatus.ERROR, null, null));
        }
        return payment.flatMap(CryptoPaymentPlugin::outcome);
    }

    static Optional<PaymentOutcome> outcome(CryptoPayment payment) {
        return switch (payment.getStatus()) {
            case CONFIRMED -> Optional.of(new PaymentOutcome(TransactionStatus.SUCCESS, payment.getTxHash(),
                    payment.getBlockTime()));
            case EXPIRED -> Optional.of(new PaymentOutcome(TransactionStatus.FAILED, null, null));
            case WAITING -> Optional.empty();
        };
    }

    /** Zaokruzuje se navise, da prodavac nikad ne dobije manje od cene. */
    static BigInteger amountWei(BigDecimal amount, BigDecimal rate, int tag) {
        return amount.divide(rate, PRICE_SCALE, RoundingMode.CEILING)
                .movePointRight(18)
                .toBigIntegerExact()
                .add(BigInteger.valueOf(tag));
    }
}
