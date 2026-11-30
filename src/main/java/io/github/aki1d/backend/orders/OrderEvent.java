package io.github.aki1d.backend.orders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Published contract of the {@code orders.events} topic. Consumers depend on this JSON shape, not
 * on this class: adding fields is backward compatible, renaming or removing them is not.
 */
record OrderEvent(
    UUID eventId,
    String type,
    UUID orderId,
    UUID customerId,
    String status,
    BigDecimal total,
    String currency,
    Instant occurredAt) {

  static final String AGGREGATE_TYPE = "order";

  static OrderEvent of(UUID eventId, String type, Order order, Instant now) {
    return new OrderEvent(
        eventId,
        type,
        order.id(),
        order.customerId(),
        order.status().name(),
        order.total(),
        order.currency(),
        now);
  }
}
