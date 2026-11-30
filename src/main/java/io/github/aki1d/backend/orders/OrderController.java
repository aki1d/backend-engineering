package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.orders.OrderDtos.OrderResponse;
import io.github.aki1d.backend.orders.OrderDtos.OrderSummary;
import io.github.aki1d.backend.orders.OrderDtos.PlaceOrderRequest;
import io.github.aki1d.backend.security.CurrentUser;
import io.github.aki1d.backend.shared.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Validated
@RestController
@RequestMapping("/api/v1/orders")
class OrderController {

  static final String IDEMPOTENCY_KEY = "Idempotency-Key";
  static final String REPLAYED = "Idempotent-Replayed";
  private static final int MAX_PAGE_SIZE = 100;

  private final IdempotentOrderPlacement placement;
  private final OrderService orders;
  private final OrderPaymentService payments;

  OrderController(
      IdempotentOrderPlacement placement, OrderService orders, OrderPaymentService payments) {
    this.placement = placement;
    this.orders = orders;
    this.payments = payments;
  }

  /**
   * The {@code Idempotency-Key} header is required: placing an order is not idempotent by nature,
   * and a client that times out must be able to retry without ordering twice.
   */
  @PostMapping
  ResponseEntity<OrderResponse> place(
      @AuthenticationPrincipal Jwt jwt,
      @RequestHeader(IDEMPOTENCY_KEY) @Pattern(regexp = "[A-Za-z0-9_-]{8,100}") String key,
      @Valid @RequestBody PlaceOrderRequest request) {
    var result = placement.place(CurrentUser.id(jwt), key, request);
    var body = OrderResponse.from(result.order());
    if (result.replayed()) {
      return ResponseEntity.ok().header(REPLAYED, "true").body(body);
    }
    return ResponseEntity.created(URI.create("/api/v1/orders/" + body.id())).body(body);
  }

  @GetMapping
  PageResponse<OrderSummary> list(
      @AuthenticationPrincipal Jwt jwt,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size) {
    var pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
    return PageResponse.of(orders.list(CurrentUser.id(jwt), pageable), OrderSummary::from);
  }

  @GetMapping("/{orderId}")
  OrderResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
    Order order =
        CurrentUser.isAdmin(jwt)
            ? orders.load(orderId)
            : orders.loadOwned(orderId, CurrentUser.id(jwt));
    return OrderResponse.from(order);
  }

  @PostMapping("/{orderId}/cancel")
  OrderResponse cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
    return OrderResponse.from(orders.cancel(orderId, CurrentUser.id(jwt)));
  }

  @PostMapping("/{orderId}/payment")
  OrderResponse pay(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderId) {
    return OrderResponse.from(payments.pay(orderId, CurrentUser.id(jwt)));
  }
}
