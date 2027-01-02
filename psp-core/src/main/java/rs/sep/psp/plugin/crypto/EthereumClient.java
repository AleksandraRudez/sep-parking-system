package rs.sep.psp.plugin.crypto;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Cita Ethereum mrezu preko JSON-RPC-a. Samo citanje: PSP ne potpisuje transakcije i nema nijedan privatni kljuc. */
@Component
public class EthereumClient {

    private static final Logger log = LoggerFactory.getLogger(EthereumClient.class);

    private final RestClient restClient;
    private final CryptoProperties props;
    private final Set<String> verifiedNodes = ConcurrentHashMap.newKeySet();

    public EthereumClient(RestClient.Builder builder, CryptoProperties props) {
        this.restClient = builder.build();
        this.props = props;
    }

    public long latestBlockNumber() {
        return toBigInteger(call("eth_blockNumber", List.of())).longValueExact();
    }

    /** Blok sa svim transakcijama; prazno ako ga cvor jos nema. */
    public Optional<Block> block(long number) {
        JsonNode block = call("eth_getBlockByNumber", List.of("0x" + Long.toHexString(number), true));
        if (block.isNull()) {
            return Optional.empty();
        }
        List<Transfer> transfers = new ArrayList<>();
        for (JsonNode tx : block.path("transactions")) {
            // Kod pravljenja ugovora polje "to" je null
            if (tx.hasNonNull("to")) {
                transfers.add(new Transfer(tx.get("hash").asText(), tx.get("from").asText(), tx.get("to").asText(),
                        toBigInteger(tx.get("value"))));
            }
        }
        return Optional.of(new Block(number,
                Instant.ofEpochSecond(toBigInteger(block.get("timestamp")).longValueExact()), transfers));
    }

    /** Transakcija moze da udje u blok i da ipak ne uspe; tada novac nije prebacen. */
    public boolean succeeded(String txHash) {
        JsonNode receipt = call("eth_getTransactionReceipt", List.of(txHash));
        if (receipt.isNull()) {
            throw new IllegalStateException("Cvor jos nema potvrdu transakcije " + txHash);
        }
        return toBigInteger(receipt.get("status")).equals(BigInteger.ONE);
    }

    private JsonNode call(String method, List<?> params) {
        RuntimeException last = null;
        for (String url : props.rpcUrls()) {
            try {
                verifyNetwork(url);
                return rpc(url, method, params);
            } catch (RuntimeException e) {
                log.warn("Ethereum cvor {} nije odgovorio na {}: {}", url, method, e.getMessage());
                last = e;
            }
        }
        throw new IllegalStateException("Nijedan Ethereum cvor nije dostupan", last);
    }

    /** Pogresno podesen cvor (npr. glavna mreza umesto testne) ne sme da potvrdi uplatu. */
    private void verifyNetwork(String url) {
        if (verifiedNodes.contains(url)) {
            return;
        }
        long chainId = toBigInteger(rpc(url, "eth_chainId", List.of())).longValueExact();
        if (chainId != props.chainId()) {
            throw new IllegalStateException("cvor je na mrezi " + chainId + ", ocekivana " + props.chainId());
        }
        verifiedNodes.add(url);
    }

    private JsonNode rpc(String url, String method, List<?> params) {
        JsonNode response = restClient.post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params))
                .retrieve()
                .body(JsonNode.class);
        if (response == null || response.hasNonNull("error") || !response.has("result")) {
            throw new IllegalStateException("neispravan odgovor: " + (response == null ? null : response.get("error")));
        }
        return response.get("result");
    }

    private static BigInteger toBigInteger(JsonNode hex) {
        return new BigInteger(hex.asText().substring(2), 16);
    }

    public record Block(long number, Instant timestamp, List<Transfer> transfers) {
    }

    public record Transfer(String hash, String from, String to, BigInteger valueWei) {
    }
}
