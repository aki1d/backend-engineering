package io.github.aki1d.backend.notifications;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

/**
 * Pushes order updates to the customer's private STOMP queue ({@code /user/queue/orders}).
 *
 * <p>The simple in-memory broker only reaches clients connected to <em>this</em> instance. With
 * several instances behind a load balancer, a customer connected to instance B would miss events
 * consumed by instance A; that needs a broker relay (RabbitMQ/ActiveMQ STOMP) or a fan-out topic
 * consumed by every instance.
 */
@Component
class OrderStatusNotifier {

  static final String DESTINATION = "/queue/orders";

  private final SimpMessagingTemplate messaging;

  OrderStatusNotifier(SimpMessagingTemplate messaging) {
    this.messaging = messaging;
  }

  void publish(OrderNotification event) {
    messaging.convertAndSendToUser(event.customerId().toString(), DESTINATION, event);
  }
}
