package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

/** Remembers which order an {@code Idempotency-Key} produced, and for which request body. */
@Entity
@Table(name = "idempotency_keys")
class IdempotencyRecord extends AssignedIdEntity<IdempotencyRecord.Key> {

  @EmbeddedId private Key key;

  @Column(name = "request_hash", nullable = false)
  private String requestHash;

  @Column(name = "order_id", nullable = false)
  private UUID orderId;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected IdempotencyRecord() {
    // for JPA
  }

  @Override
  public Key getId() {
    return key;
  }

  IdempotencyRecord(Key key, String requestHash, UUID orderId, Instant createdAt) {
    this.key = key;
    this.requestHash = requestHash;
    this.orderId = orderId;
    this.createdAt = createdAt;
  }

  String requestHash() {
    return requestHash;
  }

  UUID orderId() {
    return orderId;
  }

  /** Keys are scoped per user: two users may legitimately pick the same key. */
  @Embeddable
  record Key(
      @Column(name = "user_id") UUID userId,
      @Column(name = "idempotency_key") String idempotencyKey)
      implements Serializable {

    @Serial private static final long serialVersionUID = 1L;
  }
}
