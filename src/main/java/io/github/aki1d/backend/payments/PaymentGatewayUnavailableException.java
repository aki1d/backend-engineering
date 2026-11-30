package io.github.aki1d.backend.payments;

import java.io.Serial;

/**
 * The provider could not be reached or failed on its side (5xx, timeout). Worth retrying, and
 * counted by the circuit breaker.
 */
public class PaymentGatewayUnavailableException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public PaymentGatewayUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
