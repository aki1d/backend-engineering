package io.github.aki1d.backend.payments;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.support.Infrastructure;
import io.github.aki1d.backend.support.IntegrationTest;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/**
 * Payment calls against a simulated provider: success, transient failures that are retried,
 * timeouts, declines that must not be retried, and the circuit breaker opening.
 */
class PaymentResilienceIT extends IntegrationTest {

  private static final String CHARGES = "/charges";
  private static final WireMockServer PROVIDER = Infrastructure.PAYMENT_PROVIDER;
  private static final String CHARGED = "{\"chargeId\": \"ch_1\", \"status\": \"SUCCEEDED\"}";

  @Autowired private CircuitBreakerRegistry circuitBreakers;
  @Autowired private PaymentGatewayClient gateway;

  private TestUser customer;
  private String orderId;

  @BeforeEach
  void setUp() throws Exception {
    PROVIDER.resetAll();
    circuitBreakers.circuitBreaker("payment-gateway").reset();
    customer = newUser();
    orderId = placeOrder(newAdmin(), customer);
  }

  @Test
  void successfulChargeMarksTheOrderPaidAndSendsTheIdempotencyKey() throws Exception {
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES).willReturn(okJson(CHARGED)));

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));

    PROVIDER.verify(
        postRequestedFor(urlEqualTo(CHARGES))
            .withHeader("Idempotency-Key", equalTo("order-" + orderId)));
  }

  @Test
  void transientServerErrorsAreRetried() throws Exception {
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES)
            .inScenario("flaky")
            .whenScenarioStateIs(Scenario.STARTED)
            .willReturn(aResponse().withStatus(503))
            .willSetStateTo("recovered"));
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES)
            .inScenario("flaky")
            .whenScenarioStateIs("recovered")
            .willReturn(okJson(CHARGED)));

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("PAID"));
    PROVIDER.verify(2, postRequestedFor(urlEqualTo(CHARGES)));
  }

  @Test
  void declinesAreNotRetried() throws Exception {
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES)
            .willReturn(aResponse().withStatus(402)));

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
        .andExpect(status().isPaymentRequired())
        .andExpect(jsonPath("$.code").value("payment-declined"));
    PROVIDER.verify(1, postRequestedFor(urlEqualTo(CHARGES)));
  }

  @Test
  void slowProviderTimesOutAndTheOrderStaysPayable() throws Exception {
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES)
            .willReturn(okJson(CHARGED).withFixedDelay(5_000)));

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("payment-unavailable"));

    mvc.perform(customer.authorize(get("/api/v1/orders/" + orderId)))
        .andExpect(jsonPath("$.status").value("PLACED"));
  }

  @Test
  void circuitOpensAfterRepeatedFailuresAndThenFailsFast() throws Exception {
    PROVIDER.stubFor(
        com.github.tomakehurst.wiremock.client.WireMock.post(CHARGES)
            .willReturn(aResponse().withStatus(500)));

    // minimum-number-of-calls is 5 with a 50% failure threshold; 2 requests x 3 attempts = 6.
    for (int i = 0; i < 2; i++) {
      mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
          .andExpect(status().isServiceUnavailable());
    }
    org.assertj.core.api.Assertions.assertThat(gateway.circuitState())
        .isEqualTo(CircuitBreaker.State.OPEN);
    int callsBefore = PROVIDER.getAllServeEvents().size();

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/payment")))
        .andExpect(status().isServiceUnavailable());

    // The open breaker rejected the call without touching the provider.
    org.assertj.core.api.Assertions.assertThat(PROVIDER.getAllServeEvents()).hasSize(callsBefore);
  }

  private String placeOrder(TestUser admin, TestUser buyer) throws Exception {
    String sku = "SKU-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
    String product =
        mvc.perform(
                admin
                    .authorize(post("/api/v1/products"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"sku": "%s", "name": "Item", "category": "payments-it",
                         "price": 25.00, "currency": "EUR", "stock": 5}
                        """
                            .formatted(sku)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long productId = ((Number) JsonPath.read(product, "$.id")).longValue();
    String order =
        mvc.perform(
                buyer
                    .authorize(post("/api/v1/orders"))
                    .header("Idempotency-Key", "key-" + UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"lines": [{"productId": %d, "quantity": 1}]}"""
                            .formatted(productId)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(order, "$.id");
  }
}
