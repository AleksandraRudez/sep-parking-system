package rs.sep.parking.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import rs.sep.parking.session.ParkingExtension;
import rs.sep.parking.session.ParkingExtensionService;
import rs.sep.parking.session.ParkingSessionService;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Rezerva za webhook: ako PSP-ov webhook ne stigne (parking nije radio, mreza je pukla...), parking na svakih
 * 30 s sam pita PSP za status naloga koji cekaju uplatu (GET /api/v1/payments?merchantOrderId=...).
 * Parking nikad sam ne zatvara nalog; status menja samo na osnovu konacnog ishoda koji vrati PSP.
 */
@Component
public class PaymentStatusPoller {

    private static final Logger log = LoggerFactory.getLogger(PaymentStatusPoller.class);

    private final ParkingSessionService sessions;
    private final ParkingExtensionService extensions;
    private final PaymentStatusRecorder payments;
    private final PspClient psp;
    private final Duration checkAfter;

    public PaymentStatusPoller(ParkingSessionService sessions, ParkingExtensionService extensions,
                               PaymentStatusRecorder payments, PspClient psp,
                               @Value("${parking.payment-check-after:30s}") Duration checkAfter) {
        this.sessions = sessions;
        this.extensions = extensions;
        this.payments = payments;
        this.psp = psp;
        this.checkAfter = checkAfter;
    }

    @Scheduled(fixedDelayString = "${parking.payment-check-interval:30s}", initialDelayString = "20s")
    public void checkWaitingPayments() {
        List<String> orderIds = new ArrayList<>(sessions.ordersWaitingForPayment(checkAfter));
        orderIds.addAll(extensions.ordersWaitingForPayment(checkAfter));
        for (String orderId : orderIds) {
            try {
                PspClient.PaymentStatus payment = psp.statusByOrder(orderId);
                if (payments.record(payment)) {
                    log.info("Provera statusa: parking nalog {} dobio ishod {} (webhook nije stigao)", orderId,
                            payment.status());
                }
            } catch (HttpClientErrorException.NotFound e) {
                log.debug("PSP jos nema transakciju za nalog {}", orderId);
                if (ParkingExtension.isExtensionOrder(orderId)) {
                    extensions.abandonIfNeverStarted(orderId);
                } else {
                    sessions.abandonIfNeverStarted(orderId);
                }
            } catch (RuntimeException e) {
                log.warn("Provera statusa naloga {} nije uspela: {}", orderId, e.getMessage());
            }
        }
    }
}
