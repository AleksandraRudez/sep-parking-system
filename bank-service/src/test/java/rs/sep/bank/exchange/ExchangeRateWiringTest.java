package rs.sep.bank.exchange;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import rs.sep.bank.config.BankProperties;

import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Proverava da Spring ispravno pravi servis za kurs iz podesavanja u application.yml. */
class ExchangeRateWiringTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(TestConfig.class)
            .withPropertyValues(
                    "bank.exchange-rates.RSD=1",
                    "bank.exchange-rates.EUR=117.20",
                    "bank.exchange-api.enabled=false",
                    "bank.exchange-api.url=http://localhost:1/rates",
                    "bank.exchange-api.refresh-interval=30m");

    @Test
    void serviceIsCreatedFromApplicationProperties() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(ExchangeApiProperties.class).refreshInterval()).isEqualTo(Duration.ofMinutes(30));
            assertThat(context.getBean(ExchangeApiProperties.class).timeout()).isEqualTo(Duration.ofSeconds(3));
            assertThat(context.getBean(ExchangeRateService.class).rateToRsd("EUR")).isEqualByComparingTo("117.20");
        });
    }

    @Configuration
    @EnableConfigurationProperties({BankProperties.class, ExchangeApiProperties.class})
    @Import({ExchangeRateService.class, NbsRateClient.class})
    static class TestConfig {

        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }
    }
}
