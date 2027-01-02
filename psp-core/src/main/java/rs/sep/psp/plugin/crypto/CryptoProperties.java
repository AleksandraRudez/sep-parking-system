package rs.sep.psp.plugin.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * @param rpcUrls        cvorovi Ethereum mreze (JSON-RPC); sledeci se koristi ako prethodni ne odgovara
 * @param chainId        ID mreze; PSP odbija cvor neke druge mreze (11155111 je testna mreza Sepolia)
 * @param confirmations  u koliko blokova uplata mora da bude potvrdjena
 * @param lateGrace      koliko posle roka uplata jos sme da udje u blok (kupac ju je poslao na vreme)
 * @param rateUrl        API sa trenutnim kursom ETH
 * @param rateMaxAge     najstariji kurs koji se koristi ako API ne odgovara; bez svezeg kursa nema placanja
 * @param explorerUrl    sajt na kome se transakcija moze proveriti
 */
@ConfigurationProperties(prefix = "psp.crypto")
public record CryptoProperties(List<String> rpcUrls, long chainId, String networkName, int confirmations,
                               Duration lateGrace, String rateUrl, Duration rateMaxAge, String explorerUrl) {
}
