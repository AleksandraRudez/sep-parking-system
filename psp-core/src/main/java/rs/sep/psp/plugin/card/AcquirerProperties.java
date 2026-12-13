package rs.sep.psp.plugin.card;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Veza sa Acquirer bankom.
 *
 * @param hmacSecret zajednicka tajna PSP-a i banke kojom se potpisuju poruke
 * @param pspId      oznaka ovog PSP-a kod banke; banka proverava da li PSP zastupa prodavca
 */
@ConfigurationProperties(prefix = "psp.acquirer")
public record AcquirerProperties(String baseUrl, String hmacSecret, String pspId) {
}
