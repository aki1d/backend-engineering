package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.payments.PaymentDeclinedException;
import io.github.aki1d.backend.payments.PaymentGatewayClient;
import io.github.aki1d.backend.payments.PaymentGatewayClient.ChargeRequest;
import io.github.aki1d.backend.payments.PaymentGatewayUnavailableException;
import io.github.aki1d.backend.shared.ApiException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Pays for an order. Deliberately <b>not</b> {@code @Transactional}: the remote call can take
 * seconds, and holding a database transaction (and its row locks and pooled connection) open across
 * a network call to a third party is a classic way to exhaust the connection pool.
 *
 * <p>Instead: check the order in one short transaction, call the provider with no transaction open,
 * then record the result in a second short transaction. If the process crashes between the charge
 * and the second transaction, the client retries; the provider sees the same idempotency key and
 * returns the original charge instead of charging twice.
 */
@Service
class OrderPaymentService {

  private static final Logger log = LoggerFactory.getLogger(OrderPaymentService.class);

  private final OrderService orders;
  private final PaymentGatewayClient gateway;

  OrderPaymentService(OrderService orders, PaymentGatewayClient gateway) {
    this.orders = orders;
    this.gateway = gateway;
  }

  Order pay(UUID orderId, UUID customerId) {
    Order order = orders.loadOwned(orderId, customerId);
    if (order.status() != OrderStatus.PLACED) {
      throw ApiException.conflict("invalid-order-state", "Order is " + order.status() + ".");
    }
    try {
      gateway.charge(
          new ChargeRequest(order.id().toString(), order.total(), order.currency()),
          "order-" + order.id());
    } catch (PaymentDeclinedException e) {
      throw new ApiException(HttpStatus.PAYMENT_REQUIRED, "payment-declined", e.getMessage());
    } catch (PaymentGatewayUnavailableException | CallNotPermittedException e) {
      log.warn("Payment for order {} failed: provider unavailable", orderId, e);
      throw new ApiException(
          HttpStatus.SERVICE_UNAVAILABLE,
          "payment-unavailable",
          "The payment provider is unavailable. The order is kept; retry the payment later.");
    }
    return orders.markPaid(orderId);
  }
}
