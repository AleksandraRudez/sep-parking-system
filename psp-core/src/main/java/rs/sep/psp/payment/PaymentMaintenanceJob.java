package rs.sep.psp.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Zakazani poslovi PSP-a, na svakih 30 s:
 * <ul>
 *   <li>zatvara transakcije u kojima kupac nije izabrao nacin placanja do isteka roka (EXPIRED),</li>
 *   <li>rekoncilijacija: za placanja koja cekaju ishod, a callback nije stigao, pita servis za placanje za status.</li>
 * </ul>
 */
@Component
public class PaymentMaintenanceJob {

    private static final Logger log = LoggerFactory.getLogger(PaymentMaintenanceJob.class);

    private final PaymentService payments;
    private final Duration reconcileAfter;

    public PaymentMaintenanceJob(PaymentService payments,
                                 @Value("${psp.payment.reconcile-after:30s}") Duration reconcileAfter) {
        this.payments = payments;
        this.reconcileAfter = reconcileAfter;
    }

    @Scheduled(fixedDelayString = "${psp.payment.reconcile-interval:30s}", initialDelayString = "20s")
    public void run() {
        try {
            payments.expireAbandonedCheckouts();
        } catch (RuntimeException e) {
            log.error("Zatvaranje isteklih transakcija nije uspelo", e);
        }
        try {
            payments.reconcilePending(reconcileAfter);
        } catch (RuntimeException e) {
            log.error("Rekoncilijacija nije uspela", e);
        }
    }
}
