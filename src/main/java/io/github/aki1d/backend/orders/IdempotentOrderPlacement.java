package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.orders.OrderDtos.PlaceOrderRequest;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Non-transactional wrapper around {@link OrderService#place}.
 *
 * <p>When two requests with the same key race, the loser's transaction fails on the primary key and
 * is rolled back by PostgreSQL. Nothing more can be done inside that transaction, so the retry has
 * to start a new one from outside, and then finds the winner's order and replays it.
 */
@Component
class IdempotentOrderPlacement {

  /** Keys older than this may be reused; a retry after a day is treated as a new request. */
  static final Duration KEY_RETENTION = Duration.ofHours(24);

  private final OrderService orderService;
  private final Clock clock;

  IdempotentOrderPlacement(OrderService orderService, Clock clock) {
    this.orderService = orderService;
    this.clock = clock;
  }

  OrderService.Placement place(UUID customerId, String key, PlaceOrderRequest request) {
    try {
      return orderService.place(customerId, key, request);
    } catch (DataIntegrityViolationException concurrentDuplicate) {
      return orderService.place(customerId, key, request);
    }
  }

  @Scheduled(cron = "0 15 * * * *")
  void purgeExpiredKeys() {
    orderService.deleteIdempotencyKeysBefore(clock.instant().minus(KEY_RETENTION));
  }
}
