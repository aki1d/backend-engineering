package io.github.aki1d.backend.payments;

import java.io.Serial;

/**
 * The provider answered and said no (4xx). A business outcome: retrying would give the same answer,
 * and it says nothing about the provider's health, so the circuit breaker ignores it.
 */
public class PaymentDeclinedException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public PaymentDeclinedException(String message) {
    super(message);
  }
}
