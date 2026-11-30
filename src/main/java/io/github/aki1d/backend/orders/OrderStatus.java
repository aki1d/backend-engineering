package io.github.aki1d.backend.orders;

import java.util.Set;

/**
 * Order lifecycle. Allowed transitions are data, not scattered {@code if}s, so the full state
 * machine is visible in one place and testable exhaustively.
 *
 * <pre>
 *   PLACED --pay--> PAID
 *   PLACED --cancel--> CANCELLED
 * </pre>
 *
 * Refunds (PAID to REFUNDED) are out of scope.
 */
public enum OrderStatus {
  PLACED,
  PAID,
  CANCELLED;

  boolean canTransitionTo(OrderStatus target) {
    return switch (this) {
      case PLACED -> Set.of(PAID, CANCELLED).contains(target);
      case PAID, CANCELLED -> false;
    };
  }
}
