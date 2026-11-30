package io.github.aki1d.backend.notifications;

import io.github.aki1d.backend.jobs.JobQueue;
import java.time.Clock;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumes order events: pushes a live update to the customer and, for new orders, schedules a
 * confirmation email.
 *
 * <p><b>Idempotent consumer:</b> Kafka redelivers after a rebalance or a crash before the offset
 * commit. The event id is inserted into {@code processed_events} in the same transaction as the job
 * enqueue, so a redelivered event hits the primary key and is skipped, and the email is never
 * scheduled twice.
 *
 * <p>The WebSocket push happens after that transaction commits. It is best-effort: a client that is
 * offline at that moment fetches the order state over REST when it reconnects.
 */
@Component
class OrderEventsListener {

  static final String CONSUMER_NAME = "notifications";
  static final String CONFIRMATION_JOB = "order-confirmation-email";

  private static final Logger log = LoggerFactory.getLogger(OrderEventsListener.class);

  private final ProcessedEventRepository processedEvents;
  private final JobQueue jobQueue;
  private final OrderStatusNotifier notifier;
  private final TransactionTemplate transactions;
  private final JsonMapper jsonMapper;
  private final Clock clock;

  OrderEventsListener(
      ProcessedEventRepository processedEvents,
      JobQueue jobQueue,
      OrderStatusNotifier notifier,
      TransactionTemplate transactions,
      JsonMapper jsonMapper,
      Clock clock) {
    this.processedEvents = processedEvents;
    this.jobQueue = jobQueue;
    this.notifier = notifier;
    this.transactions = transactions;
    this.jsonMapper = jsonMapper;
    this.clock = clock;
  }

  @KafkaListener(topics = "orders.events", groupId = CONSUMER_NAME)
  void onOrderEvent(ConsumerRecord<String, String> record) {
    OrderNotification event = jsonMapper.readValue(record.value(), OrderNotification.class);
    Boolean firstDelivery =
        transactions.execute(
            status -> {
              if (processedEvents.existsById(event.eventId())) {
                return false;
              }
              processedEvents.save(
                  new ProcessedEvent(event.eventId(), CONSUMER_NAME, clock.instant()));
              if ("ORDER_PLACED".equals(event.type())) {
                jobQueue.enqueue(CONFIRMATION_JOB, record.value());
              }
              return true;
            });
    if (Boolean.TRUE.equals(firstDelivery)) {
      pushBestEffort(event);
    } else {
      log.info("Skipping already processed event {}", event.eventId());
    }
  }

  /**
   * A failed push must not fail the record: Kafka would redeliver it, the dedup check would skip
   * it, and the push would be lost anyway, after pointless retries.
   */
  private void pushBestEffort(OrderNotification event) {
    try {
      notifier.publish(event);
    } catch (RuntimeException e) {
      log.warn("WebSocket push for event {} failed", event.eventId(), e);
    }
  }
}
