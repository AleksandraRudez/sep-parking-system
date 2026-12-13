package rs.sep.psp.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Ponavljanje obavestenja prodavca (webhook).
 *
 * @param maxAttempts   posle ovoliko neuspelih pokusaja obavestenje dobija status FAILED
 * @param initialDelay  razmak posle prvog neuspeha; svaki sledeci je dvostruko duzi
 * @param maxDelay      najduzi razmak izmedju dva pokusaja
 */
@ConfigurationProperties(prefix = "psp.webhook")
public record WebhookProperties(int maxAttempts, Duration initialDelay, Duration maxDelay) {

    /** Razmak pre sledeceg pokusaja posle {@code failedAttempts} neuspeha: 10 s, 20 s, 40 s, ... najvise maxDelay. */
    public Duration delayAfter(int failedAttempts) {
        long factor = 1L << Math.min(Math.max(failedAttempts - 1, 0), 20);
        Duration delay = initialDelay.multipliedBy(factor);
        return delay.compareTo(maxDelay) > 0 ? maxDelay : delay;
    }
}
