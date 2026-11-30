package io.github.aki1d.backend.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox rows to Kafka.
 *
 * <p>Delivery is <b>at least once</b>: if the process dies after Kafka acknowledged a message but
 * before the row is marked published, the message is sent again. Consumers therefore deduplicate by
 * the {@code event-id} header.
 *
 * <p>Within a batch, the first failure stops the batch. Continuing would publish later events of
 * the same order before the failed earlier one, and consumers would see them out of order.
 */
@Component
public class OutboxRelay {

  public static final String TOPIC = "orders.events";
  public static final String EVENT_ID_HEADER = "event-id";
  public static final String EVENT_TYPE_HEADER = "event-type";

  private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);
  private static final Duration SEND_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration MAX_RETRY_DELAY = Duration.ofMinutes(5);

  private final OutboxRepository repository;
  private final KafkaTemplate<String, String> kafka;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final int batchSize;

  OutboxRelay(
      OutboxRepository repository,
      KafkaTemplate<String, String> kafka,
      TransactionTemplate transactions,
      Clock clock,
      @Value("${app.outbox.batch-size}") int batchSize,
      MeterRegistry meterRegistry) {
    this.repository = repository;
    this.kafka = kafka;
    this.transactions = transactions;
    this.clock = clock;
    this.batchSize = batchSize;
    // Outbox backlog is the key health signal of this pattern: a growing value means events are
    // not reaching consumers.
    Gauge.builder("outbox.pending", repository, OutboxRepository::countByPublishedAtIsNull)
        .register(meterRegistry);
  }

  @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms}")
  public void publishPending() {
    Integer published = transactions.execute(status -> publishBatch());
    if (published != null && published > 0) {
      log.debug("Published {} outbox events", published);
    }
  }

  private int publishBatch() {
    Instant now = clock.instant();
    List<OutboxEvent> batch = repository.lockPublishable(now, batchSize);
    int published = 0;
    for (OutboxEvent event : batch) {
      try {
        send(event);
        event.markPublished(clock.instant());
        published++;
      } catch (ExecutionException | TimeoutException e) {
        event.recordFailure(now, retryDelay(event.attempts()));
        log.warn("Publishing outbox event {} failed, will retry", event.id(), e);
        break;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      }
    }
    return published;
  }

  private void send(OutboxEvent event)
      throws ExecutionException, TimeoutException, InterruptedException {
    // Keyed by aggregate id: all events of one order land in the same partition, in order.
    ProducerRecord<String, String> record =
        new ProducerRecord<>(TOPIC, event.aggregateId(), event.payload());
    record.headers().add(EVENT_ID_HEADER, event.id().toString().getBytes(StandardCharsets.UTF_8));
    record.headers().add(EVENT_TYPE_HEADER, event.eventType().getBytes(StandardCharsets.UTF_8));
    kafka.send(record).get(SEND_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
  }

  static Duration retryDelay(int previousAttempts) {
    long seconds = 1L << Math.min(previousAttempts, 20);
    Duration delay = Duration.ofSeconds(seconds);
    return delay.compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay;
  }
}
