package rs.sep.parking.payment;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import rs.sep.parking.config.ParkingProperties;
import rs.sep.parking.session.ParkingSession;

import java.math.BigDecimal;
import java.time.Instant;

@Component
public class PspClient {

    private final RestClient restClient;

    public PspClient(ParkingProperties properties, RestClient.Builder builder) {
        if (properties.psp().merchantId() == null || properties.psp().merchantId().isBlank()
                || properties.psp().apiKey() == null || properties.psp().apiKey().isBlank()) {
            throw new IllegalStateException("PSP_MERCHANT_ID i PSP_API_KEY moraju biti podešeni u parking-service/.env.");
        }
        this.restClient = builder
                .baseUrl(properties.psp().baseUrl())
                .defaultHeader("X-Merchant-Id", properties.psp().merchantId())
                .defaultHeader("X-Api-Key", properties.psp().apiKey())
                .build();
    }

    public InitResponse initialize(ParkingSession session) {
        return initialize(session.getAmount(), session.getCurrency(), session.getMerchantOrderId());
    }

    public InitResponse initialize(BigDecimal amount, String currency, String merchantOrderId) {
        InitResponse response = restClient.post()
                .uri("/api/v1/payments")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new InitRequest(amount, currency, merchantOrderId, Instant.now()))
                .retrieve()
                .body(InitResponse.class);
        if (response == null || response.paymentUrl() == null || response.paymentUrl().isBlank()
                || response.paymentId() == null || response.paymentId().isBlank()) {
            throw new IllegalStateException("PSP nije vratio identifikator transakcije i adresu za plaćanje.");
        }
        return response;
    }

    public PaymentStatus statusByOrder(String merchantOrderId) {
        PaymentStatus response = restClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/v1/payments")
                        .queryParam("merchantOrderId", merchantOrderId)
                        .build())
                .retrieve()
                .body(PaymentStatus.class);
        if (response == null) {
            throw new IllegalStateException("PSP nije vratio status transakcije.");
        }
        return response;
    }

    public record InitRequest(BigDecimal amount, String currency, String merchantOrderId, Instant merchantTimestamp) {
    }

    public record InitResponse(String paymentId, String paymentUrl, String status) {
    }

    public record PaymentStatus(String paymentId, String merchantOrderId, String status, BigDecimal amount,
                                String currency, String paymentMethod, String globalTransactionId) {
    }
}
