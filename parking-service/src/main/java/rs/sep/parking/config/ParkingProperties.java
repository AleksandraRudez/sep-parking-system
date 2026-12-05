package rs.sep.parking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "parking")
public record ParkingProperties(String publicUrl, Psp psp) {

    public record Psp(String baseUrl, String merchantId, String apiKey) {
    }
}
