package io.github.aki1d.backend.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.aki1d.backend.orders.OrderDtos.LineRequest;
import io.github.aki1d.backend.orders.OrderDtos.PlaceOrderRequest;
import io.github.aki1d.backend.shared.ApiException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OrderTest {

  private static final Instant NOW = Instant.parse("2026-11-01T10:00:00Z");

  private static Order newOrder() {
    return new Order(UUID.randomUUID(), UUID.randomUUID(), "EUR", NOW);
  }

  @Test
  void totalIsTheSumOfLinePricesTimesQuantities() {
    Order order = newOrder();
    order.addLine(1, 3, new BigDecimal("2.50"), "EUR");
    order.addLine(2, 1, new BigDecimal("10.00"), "EUR");

    assertThat(order.total()).isEqualByComparingTo("17.50");
    assertThat(order.lines()).hasSize(2);
  }

  @Test
  void rejectsLinesInAnotherCurrency() {
    Order order = newOrder();

    assertThatThrownBy(() -> order.addLine(1, 1, BigDecimal.ONE, "USD"))
        .isInstanceOf(ApiException.class)
        .hasMessageContaining("currency");
  }

  @ParameterizedTest(name = "{0} -> {1} allowed: {2}")
  @CsvSource({
    "PLACED, PAID, true",
    "PLACED, CANCELLED, true",
    "PLACED, PLACED, false",
    "PAID, CANCELLED, false",
    "PAID, PLACED, false",
    "CANCELLED, PAID, false",
    "CANCELLED, PLACED, false"
  })
  void stateMachineAllowsOnlyDefinedTransitions(OrderStatus from, OrderStatus to, boolean allowed) {
    assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
  }

  @Test
  void paidOrderCannotBeCancelled() {
    Order order = newOrder();
    order.markPaid();

    assertThatThrownBy(order::cancel)
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).code())
        .isEqualTo("invalid-order-state");
  }

  @Test
  void requestHashIgnoresLineOrderAndMergesDuplicates() {
    var a = new PlaceOrderRequest(List.of(new LineRequest(1, 2), new LineRequest(2, 1)));
    var b = new PlaceOrderRequest(List.of(new LineRequest(2, 1), new LineRequest(1, 2)));
    var c =
        new PlaceOrderRequest(
            List.of(new LineRequest(1, 1), new LineRequest(2, 1), new LineRequest(1, 1)));
    var different = new PlaceOrderRequest(List.of(new LineRequest(1, 3), new LineRequest(2, 1)));

    assertThat(OrderService.hash(a))
        .isEqualTo(OrderService.hash(b))
        .isEqualTo(OrderService.hash(c))
        .isNotEqualTo(OrderService.hash(different))
        .hasSize(64);
  }
}
