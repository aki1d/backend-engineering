package io.github.aki1d.backend.notifications;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Marks an event id as handled, so redeliveries are recognised and skipped. */
@Entity
@Table(name = "processed_events")
class ProcessedEvent extends AssignedIdEntity<UUID> {

  @Id
  @Column(name = "event_id")
  private UUID eventId;

  @Column(nullable = false)
  private String consumer;

  @Column(name = "processed_at", nullable = false)
  private Instant processedAt;

  protected ProcessedEvent() {
    // for JPA
  }

  ProcessedEvent(UUID eventId, String consumer, Instant processedAt) {
    this.eventId = eventId;
    this.consumer = consumer;
    this.processedAt = processedAt;
  }

  @Override
  public UUID getId() {
    return eventId;
  }
}
