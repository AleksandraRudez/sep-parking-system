package rs.sep.psp.plugin.qr;

import org.springframework.stereotype.Component;
import rs.sep.psp.common.BusinessException;
import rs.sep.psp.payment.PaymentTransaction;
import rs.sep.psp.payment.TransactionStatus;
import rs.sep.psp.plugin.PaymentOutcome;
import rs.sep.psp.plugin.PaymentPlugin;
import rs.sep.psp.plugin.PaymentStart;
import rs.sep.psp.plugin.card.AcquirerClient;

import java.util.Optional;

import static org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY;

@Component
public class QrPaymentPlugin implements PaymentPlugin {

    public static final String CODE = "QR";

    private final AcquirerClient acquirer;

    public QrPaymentPlugin(AcquirerClient acquirer) {
        this.acquirer = acquirer;
    }

    @Override
    public String code() {
        return CODE;
    }

    @Override
    public PaymentStart start(PaymentTransaction transaction) {
        String merchantId = transaction.getMerchant().getAcquirerMerchantId();
        if (merchantId == null) {
            throw new BusinessException(UNPROCESSABLE_ENTITY,
                    "Prodavac nije povezan sa bankom za IPS QR placanje");
        }
        AcquirerClient.CreatePaymentResponse response = acquirer.createQrPayment(merchantId,
                transaction.getAmount(), transaction.getCurrency(), transaction.getStan(),
                transaction.getPspTimestamp(), transaction.getExpiresAt());
        return new PaymentStart(response.paymentId(), response.paymentUrl());
    }

    @Override
    public Optional<PaymentOutcome> checkStatus(PaymentTransaction transaction) {
        String merchantId = transaction.getMerchant().getAcquirerMerchantId();
        if (merchantId == null) {
            throw new BusinessException(UNPROCESSABLE_ENTITY,
                    "Prodavac nije povezan sa bankom za IPS QR placanje");
        }
        AcquirerClient.StatusResponse response = acquirer.status(merchantId, transaction.getStan(),
                transaction.getPspTimestamp());
        return toOutcome(response.status())
                .map(status -> new PaymentOutcome(status, response.globalTransactionId(),
                        response.acquirerTimestamp()));
    }

    private static Optional<TransactionStatus> toOutcome(String bankStatus) {
        return switch (bankStatus) {
            case "SUCCESS" -> Optional.of(TransactionStatus.SUCCESS);
            case "FAILED", "EXPIRED" -> Optional.of(TransactionStatus.FAILED);
            case "ERROR" -> Optional.of(TransactionStatus.ERROR);
            default -> Optional.empty();
        };
    }
}
