package rs.sep.bank.payment;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Banka je "najdalji" sistem i jedina zna da kupac nije platio. Zato ona sama, na svakih 30 s, zatvara
 * istekle neiskoriscene forme (kartica i IPS QR) i javlja PSP-u ishod EXPIRED. PSP i parking nikad sami
 * ne zatvaraju placanje koje bi u banci jos moglo da prodje.
 */
@Component
public class ExpiredPaymentJob {

    private static final Logger log = LoggerFactory.getLogger(ExpiredPaymentJob.class);

    private final PaymentSessionService sessions;
    private final Duration stuckAfter;

    public ExpiredPaymentJob(PaymentSessionService sessions,
                             @Value("${bank.processing-timeout:60s}") Duration stuckAfter) {
        this.sessions = sessions;
        this.stuckAfter = stuckAfter;
    }

    @Scheduled(fixedDelayString = "${bank.expiry-check-interval:30s}", initialDelayString = "10s")
    public void expireAbandonedForms() {
        try {
            int expired = sessions.expireAbandoned();
            if (expired > 0) {
                log.info("Zatvoreno {} isteklih formi za placanje", expired);
            }
        } catch (RuntimeException e) {
            log.error("Zatvaranje isteklih formi nije uspelo", e);
        }
    }

    /** Placanja koja su ostala u obradi kada je banka pala; bez ovoga bi PSP i parking zauvek cekali ishod. */
    @Scheduled(fixedDelayString = "${bank.expiry-check-interval:30s}", initialDelayString = "10s")
    public void recoverStuckPayments() {
        try {
            sessions.recoverStuck(stuckAfter);
        } catch (RuntimeException e) {
            log.error("Oporavak prekinutih placanja nije uspeo", e);
        }
    }
}
