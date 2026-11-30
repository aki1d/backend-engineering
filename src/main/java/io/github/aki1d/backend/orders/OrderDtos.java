package io.github.aki1d.backend.orders;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class OrderDtos {

  static final int MAX_LINES = 50;
  static final int MAX_QUANTITY = 1_000;

  private OrderDtos() {}

  record PlaceOrderRequest(@NotEmpty @Size(max = MAX_LINES) List<@Valid LineRequest> lines) {}

  record LineRequest(@Positive long productId, @Positive @Max(MAX_QUANTITY) int quantity) {}

  record OrderResponse(
      UUID id,
      String status,
      BigDecimal total,
      String currency,
      Instant createdAt,
      List<LineResponse> lines) {

    static OrderResponse from(Order order) {
      return new OrderResponse(
          order.id(),
          order.status().name(),
          order.total(),
          order.currency(),
          order.createdAt(),
          order.lines().stream()
              .map(l -> new LineResponse(l.productId(), l.quantity(), l.unitPrice()))
              .toList());
    }
  }

  /** List view without lines: one query per page instead of one per order. */
  record OrderSummary(
      UUID id, String status, BigDecimal total, String currency, Instant createdAt) {

    static OrderSummary from(Order order) {
      return new OrderSummary(
          order.id(), order.status().name(), order.total(), order.currency(), order.createdAt());
    }
  }

  record LineResponse(long productId, int quantity, BigDecimal unitPrice) {}
}
