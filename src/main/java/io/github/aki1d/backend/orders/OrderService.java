package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.catalog.StockReservations;
import io.github.aki1d.backend.orders.OrderDtos.LineRequest;
import io.github.aki1d.backend.orders.OrderDtos.PlaceOrderRequest;
import io.github.aki1d.backend.outbox.OutboxWriter;
import io.github.aki1d.backend.shared.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Transactional core of the orders module. Every method is one database transaction. */
@Service
class OrderService {

  static final String ORDER_PLACED = "ORDER_PLACED";
  static final String ORDER_PAID = "ORDER_PAID";
  static final String ORDER_CANCELLED = "ORDER_CANCELLED";

  private final OrderRepository orders;
  private final IdempotencyRepository idempotencyKeys;
  private final StockReservations stock;
  private final OutboxWriter outbox;
  private final Clock clock;

  OrderService(
      OrderRepository orders,
      IdempotencyRepository idempotencyKeys,
      StockReservations stock,
      OutboxWriter outbox,
      Clock clock) {
    this.orders = orders;
    this.idempotencyKeys = idempotencyKeys;
    this.stock = stock;
    this.outbox = outbox;
    this.clock = clock;
  }

  record Placement(Order order, boolean replayed) {}

  /**
   * Places an order exactly once per (customer, idempotency key).
   *
   * <ol>
   *   <li>Known key, same body: return the original order (a client retry after a timeout).
   *   <li>Known key, different body: reject. Reusing a key for a different request is a client bug,
   *       and silently returning the old order would hide it.
   *   <li>New key: claim it <em>first</em> by inserting the key row and flushing. A concurrent
   *       request with the same key blocks on the primary key until this transaction ends, then
   *       fails with a unique violation and is replayed by {@link IdempotentOrderPlacement}. So
   *       stock is never reserved twice for one key.
   * </ol>
   */
  @Transactional
  public Placement place(UUID customerId, String idempotencyKey, PlaceOrderRequest request) {
    String requestHash = hash(request);
    var key = new IdempotencyRecord.Key(customerId, idempotencyKey);
    var existing = idempotencyKeys.findById(key);
    if (existing.isPresent()) {
      if (!existing.get().requestHash().equals(requestHash)) {
        throw new ApiException(
            HttpStatus.UNPROCESSABLE_CONTENT,
            "idempotency-key-reused",
            "This Idempotency-Key was already used for a different request.");
      }
      return new Placement(load(existing.get().orderId()), true);
    }

    Instant now = clock.instant();
    UUID orderId = UUID.randomUUID();
    idempotencyKeys.saveAndFlush(new IdempotencyRecord(key, requestHash, orderId, now));

    List<StockReservations.Reserved> reserved = stock.reserve(toStockRequests(request));
    Order order = new Order(orderId, customerId, reserved.getFirst().currency(), now);
    reserved.forEach(r -> order.addLine(r.productId(), r.quantity(), r.unitPrice(), r.currency()));
    orders.save(order);
    appendEvent(ORDER_PLACED, order);
    return new Placement(order, false);
  }

  @Transactional
  public Order cancel(UUID orderId, UUID customerId) {
    Order order = loadOwned(orderId, customerId);
    order.cancel();
    stock.release(
        order.lines().stream()
            .map(l -> new StockReservations.Request(l.productId(), l.quantity()))
            .toList());
    appendEvent(ORDER_CANCELLED, order);
    return order;
  }

  @Transactional
  public Order markPaid(UUID orderId) {
    Order order = load(orderId);
    order.markPaid();
    appendEvent(ORDER_PAID, order);
    return order;
  }

  @Transactional(readOnly = true)
  public Order loadOwned(UUID orderId, UUID customerId) {
    Order order = load(orderId);
    if (!order.customerId().equals(customerId)) {
      // 404, not 403: do not confirm that another customer's order id exists.
      throw ApiException.notFound("Order", orderId);
    }
    return order;
  }

  @Transactional(readOnly = true)
  public Order load(UUID orderId) {
    return orders
        .findWithLinesById(orderId)
        .orElseThrow(() -> ApiException.notFound("Order", orderId));
  }

  @Transactional(readOnly = true)
  public Page<Order> list(UUID customerId, Pageable pageable) {
    return orders.findByCustomerId(customerId, pageable);
  }

  @Transactional
  public int deleteIdempotencyKeysBefore(Instant cutoff) {
    return idempotencyKeys.deleteCreatedBefore(cutoff);
  }

  private void appendEvent(String type, Order order) {
    outbox.append(
        OrderEvent.AGGREGATE_TYPE,
        order.id().toString(),
        type,
        eventId -> OrderEvent.of(eventId, type, order, clock.instant()));
  }

  /** Merges duplicate product lines, so {2 x A, 1 x A} reserves 3 x A in one step. */
  private static List<StockReservations.Request> toStockRequests(PlaceOrderRequest request) {
    Map<Long, Integer> quantities =
        request.lines().stream()
            .collect(Collectors.toMap(LineRequest::productId, LineRequest::quantity, Integer::sum));
    return quantities.entrySet().stream()
        .map(e -> new StockReservations.Request(e.getKey(), e.getValue()))
        .sorted(Comparator.comparingLong(StockReservations.Request::productId))
        .toList();
  }

  /** Canonical form: order of lines does not matter, so [A, B] and [B, A] are the same request. */
  static String hash(PlaceOrderRequest request) {
    String canonical =
        toStockRequests(request).stream()
            .map(r -> r.productId() + "x" + r.quantity())
            .collect(Collectors.joining(";"));
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(canonical.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required by every Java platform", e);
    }
  }
}
