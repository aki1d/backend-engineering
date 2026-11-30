package io.github.aki1d.backend.notifications;

import io.github.aki1d.backend.jobs.JobHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Sends the order confirmation email for an {@code ORDER_PLACED} event. */
@Component
class OrderConfirmationJobHandler implements JobHandler {

  private final EmailSender emailSender;
  private final JsonMapper jsonMapper;

  OrderConfirmationJobHandler(EmailSender emailSender, JsonMapper jsonMapper) {
    this.emailSender = emailSender;
    this.jsonMapper = jsonMapper;
  }

  @Override
  public String type() {
    return OrderEventsListener.CONFIRMATION_JOB;
  }

  @Override
  public void handle(String payload) {
    OrderNotification order = jsonMapper.readValue(payload, OrderNotification.class);
    emailSender.send(
        new EmailSender.Email(
            order.customerId(),
            "Order " + order.orderId() + " confirmed",
            "Thank you for your order. Total: %s %s".formatted(order.total(), order.currency()),
            // Lets the mail provider drop duplicates if this job is ever delivered twice.
            "order-confirmation-" + order.orderId()));
  }
}
