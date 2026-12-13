package rs.sep.bank.payment;

/** Podaci koje kupac unosi na formi. Ne loguju se i ne cuvaju (osim poslednje 4 cifre). */
public record CardForm(String pan, String holderName, String expiry, String cvv) {

    /**
     * Record bi inace u toString ispisao PAN i CVV, pa bi ih svaki log ili poruka o gresci sa ovim objektom
     * sacuvala u citljivom obliku (PCI DSS 3.3/3.4). Prikazuju se samo poslednje 4 cifre PAN-a.
     */
    @Override
    public String toString() {
        String digits = pan == null ? "" : pan.replaceAll("\\D", "");
        String masked = digits.length() < 4 ? "****" : "****" + digits.substring(digits.length() - 4);
        return "CardForm[pan=" + masked + ", holderName=***, expiry=**/**, cvv=***]";
    }
}
