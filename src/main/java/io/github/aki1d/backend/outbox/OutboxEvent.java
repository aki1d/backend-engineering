package io.github.aki1d.backend.outbox;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox_events")
public class OutboxEvent extends AssignedIdEntity<UUID> {

  @Id private UUID id;

  @Column(name = "aggregate_type", nullable = false)
  private String aggregateType;

  @Column(name = "aggregate_id", nullable = false)
  private String aggregateId;

  @Column(name = "event_type", nullable = false)
  private String eventType;

  @Column(nullable = false)
  private String payload;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "published_at")
  private Instant publishedAt;

  @Column(nullable = false)
  private int attempts;

  @Column(name = "next_attempt_at", nullable = false)
  private Instant nextAttemptAt;

  protected OutboxEvent() {
    // for JPA
  }

  @Override
  public UUID getId() {
    return id;
  }

  OutboxEvent(
      UUID id,
      String aggregateType,
      String aggregateId,
      String eventType,
      String payload,
      Instant now) {
    this.id = id;
    this.aggregateType = aggregateType;
    this.aggregateId = aggregateId;
    this.eventType = eventType;
    this.payload = payload;
    this.createdAt = now;
    this.nextAttemptAt = now;
  }

  void markPublished(Instant now) {
    this.publishedAt = now;
    this.attempts++;
  }

  void recordFailure(Instant now, Duration retryDelay) {
    this.attempts++;
    this.nextAttemptAt = now.plus(retryDelay);
  }

  public UUID id() {
    return id;
  }

  public String aggregateId() {
    return aggregateId;
  }

  public String eventType() {
    return eventType;
  }

  public String payload() {
    return payload;
  }

  public int attempts() {
    return attempts;
  }

  public Instant publishedAt() {
    return publishedAt;
  }
}
