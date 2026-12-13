package rs.sep.psp.payment;

/** Stanje obavestenja prodavca o konacnom ishodu transakcije (outbox). */
public enum WebhookStatus {
    /** Transakcija jos nema konacan ishod, nema sta da se javi. */
    NONE,
    /** Ishod je poznat, obavestenje ceka slanje ili ponovni pokusaj. */
    PENDING,
    /** Prodavac je potvrdio prijem (HTTP 2xx). */
    SENT,
    /** Potroseni su svi pokusaji; prodavac i dalje moze sam da proveri status preko API-ja. */
    FAILED
}
