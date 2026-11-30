package io.github.aki1d.backend.notifications;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * This module's own view of an order event. It is parsed from the Kafka JSON rather than sharing
 * the producer's class: the notifications module depends on the published contract, not on the
 * orders module's code, so either side can be extracted into a separate service unchanged. Unknown
 * JSON fields are ignored (Jackson's default in Spring Boot), which keeps additive changes on the
 * producer side backward compatible.
 */
record OrderNotification(
    UUID eventId,
    String type,
    UUID orderId,
    UUID customerId,
    String status,
    BigDecimal total,
    String currency,
    Instant occurredAt) {}
