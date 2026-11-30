package io.github.aki1d.backend.payments;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.math.BigDecimal;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** The client against a real HTTP server (WireMock), without Spring or Docker. */
class PaymentGatewayClientTest {

  private static final PaymentGatewayClient.ChargeRequest CHARGE =
      new PaymentGatewayClient.ChargeRequest("order-1", new BigDecimal("25.00"), "EUR");

  private final WireMockServer provider =
      new WireMockServer(WireMockConfiguration.options().dynamicPort());
  private PaymentGatewayClient client;

  @BeforeEach
  void setUp() {
    provider.start();
    var retry =
        RetryConfig.custom()
            .maxAttempts(3)
            .waitDuration(Duration.ofMillis(10))
            .retryExceptions(PaymentGatewayUnavailableException.class)
            .build();
    var breaker =
        CircuitBreakerConfig.custom()
            .minimumNumberOfCalls(100)
            .recordExceptions(PaymentGatewayUnavailableException.class)
            .build();
    client =
        new PaymentGatewayClient(
            RestClient.builder(),
            new PaymentProperties(
                provider.baseUrl(), Duration.ofSeconds(1), Duration.ofMillis(500)),
            CircuitBreakerRegistry.of(breaker),
            RetryRegistry.of(retry));
  }

  @AfterEach
  void tearDown() {
    provider.stop();
  }

  @Test
  void returnsTheChargeOnSuccess() {
    provider.stubFor(
        post("/charges").willReturn(okJson("{\"chargeId\":\"ch_1\",\"status\":\"OK\"}")));

    assertThat(client.charge(CHARGE, "order-1").chargeId()).isEqualTo("ch_1");
  }

  @Test
  void retriesServerErrorsAndThenGivesUp() {
    provider.stubFor(post("/charges").willReturn(aResponse().withStatus(500)));

    assertThatThrownBy(() -> client.charge(CHARGE, "order-1"))
        .isInstanceOf(PaymentGatewayUnavailableException.class);
    provider.verify(3, postRequestedFor(urlEqualTo("/charges")));
  }

  @Test
  void doesNotRetryDeclines() {
    provider.stubFor(post("/charges").willReturn(aResponse().withStatus(402)));

    assertThatThrownBy(() -> client.charge(CHARGE, "order-1"))
        .isInstanceOf(PaymentDeclinedException.class);
    provider.verify(1, postRequestedFor(urlEqualTo("/charges")));
  }

  @Test
  void treatsReadTimeoutsAsUnavailable() {
    provider.stubFor(post("/charges").willReturn(okJson("{}").withFixedDelay(2_000)));

    assertThatThrownBy(() -> client.charge(CHARGE, "order-1"))
        .isInstanceOf(PaymentGatewayUnavailableException.class);
  }
}
