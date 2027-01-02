package rs.sep.psp.plugin.crypto;

public enum CryptoPaymentStatus {
    /** Ceka se uplata na mrezi. */
    WAITING,
    /** Uplata je nadjena i ima dovoljno potvrda. */
    CONFIRMED,
    /** Mreza je presla rok, a uplate nema. */
    EXPIRED
}
