package io.github.aki1d.backend.outbox;

import java.time.Clock;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records an event in the same database transaction as the state change that caused it.
 *
 * <p>This is the transactional outbox pattern. Publishing to Kafka directly from the service would
 * be a dual write: if the commit succeeds and the publish fails (or the other way round), the
 * database and the event stream disagree forever. Writing the event as a row makes both changes
 * atomic; {@link OutboxRelay} publishes it afterwards.
 */
@Component
public class OutboxWriter {

  private final OutboxRepository repository;
  private final JsonMapper jsonMapper;
  private final Clock clock;

  OutboxWriter(OutboxRepository repository, JsonMapper jsonMapper, Clock clock) {
    this.repository = repository;
    this.jsonMapper = jsonMapper;
    this.clock = clock;
  }

  /**
   * @param payloadFactory builds the payload from the event id, so consumers can deduplicate by an
   *     id that is stable across redeliveries
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID append(
      String aggregateType,
      String aggregateId,
      String eventType,
      Function<UUID, Object> payloadFactory) {
    UUID eventId = UUID.randomUUID();
    String payload = jsonMapper.writeValueAsString(payloadFactory.apply(eventId));
    repository.save(
        new OutboxEvent(eventId, aggregateType, aggregateId, eventType, payload, clock.instant()));
    return eventId;
  }
}
