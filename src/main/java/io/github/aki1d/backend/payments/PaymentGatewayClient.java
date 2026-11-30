package io.github.aki1d.backend.payments;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryRegistry;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.util.function.Supplier;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Client for an external payment provider, wrapped in a retry and a circuit breaker.
 *
 * <p>Decoration order is {@code Retry(CircuitBreaker(call))}: every attempt is recorded by the
 * breaker, and once it opens, further attempts fail immediately with {@code
 * CallNotPermittedException}, which is not retried. The reverse order would count three retried
 * attempts as one failure and keep hammering a provider that is already down.
 *
 * <p>Retrying a charge is only safe because every attempt carries the same {@code Idempotency-Key}:
 * the provider executes the charge at most once per key.
 */
@Component
public class PaymentGatewayClient {

  private static final String RESILIENCE_NAME = "payment-gateway";

  private final RestClient restClient;
  private final CircuitBreaker circuitBreaker;
  private final Retry retry;

  PaymentGatewayClient(
      RestClient.Builder builder,
      PaymentProperties properties,
      CircuitBreakerRegistry circuitBreakers,
      RetryRegistry retries) {
    // HTTP/1.1 explicitly: the JDK client defaults to HTTP/2 and, over plain HTTP, tries an h2c
    // upgrade on POST requests with a body, which some servers answer by resetting the stream.
    // Over HTTPS the protocol is negotiated with ALPN instead.
    JdkClientHttpRequestFactory requestFactory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build());
    requestFactory.setReadTimeout(properties.readTimeout());
    this.restClient = builder.baseUrl(properties.baseUrl()).requestFactory(requestFactory).build();
    this.circuitBreaker = circuitBreakers.circuitBreaker(RESILIENCE_NAME);
    this.retry = retries.retry(RESILIENCE_NAME);
  }

  public record ChargeRequest(String reference, BigDecimal amount, String currency) {}

  public record ChargeResponse(String chargeId, String status) {}

  /**
   * @throws PaymentDeclinedException if the provider rejected the charge
   * @throws PaymentGatewayUnavailableException if the provider failed after all retries
   * @throws io.github.resilience4j.circuitbreaker.CallNotPermittedException if the breaker is open
   */
  public ChargeResponse charge(ChargeRequest request, String idempotencyKey) {
    Supplier<ChargeResponse> call = () -> post(request, idempotencyKey);
    return Retry.decorateSupplier(retry, CircuitBreaker.decorateSupplier(circuitBreaker, call))
        .get();
  }

  public CircuitBreaker.State circuitState() {
    return circuitBreaker.getState();
  }

  private ChargeResponse post(ChargeRequest request, String idempotencyKey) {
    try {
      return restClient
          .post()
          .uri("/charges")
          .header("Idempotency-Key", idempotencyKey)
          .body(request)
          .retrieve()
          .onStatus(
              HttpStatusCode::is5xxServerError,
              (req, res) -> {
                throw new PaymentGatewayUnavailableException(
                    "Payment provider returned " + res.getStatusCode(), null);
              })
          .onStatus(
              HttpStatusCode::is4xxClientError,
              (req, res) -> {
                throw new PaymentDeclinedException(
                    "Payment provider declined the charge: " + res.getStatusCode());
              })
          .body(ChargeResponse.class);
    } catch (ResourceAccessException e) {
      // Connection refused, connect timeout or read timeout.
      throw new PaymentGatewayUnavailableException("Payment provider unreachable", e);
    }
  }
}
