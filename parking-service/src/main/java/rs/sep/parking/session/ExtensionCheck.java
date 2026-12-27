package rs.sep.parking.session;

/**
 * Odgovor na pitanje da li sesija sme da se produzi.
 *
 * @param allowed    da li je produzenje dozvoljeno
 * @param maxMinutes najvise minuta koje korisnik sada moze da dokupi (0 ako nije dozvoljeno)
 * @param reason     poruka za korisnika zasto nije dozvoljeno (null ako jeste)
 */
public record ExtensionCheck(boolean allowed, int maxMinutes, String reason) {

    static ExtensionCheck upTo(int maxMinutes) {
        return new ExtensionCheck(true, maxMinutes, null);
    }

    static ExtensionCheck denied(String reason) {
        return new ExtensionCheck(false, 0, reason);
    }
}
