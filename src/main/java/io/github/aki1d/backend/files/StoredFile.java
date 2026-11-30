package io.github.aki1d.backend.files;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "stored_files")
class StoredFile extends AssignedIdEntity<UUID> {

  @Id private UUID id;

  @Column(name = "owner_id", nullable = false)
  private UUID ownerId;

  @Column(name = "original_name", nullable = false)
  private String originalName;

  @Column(name = "content_type", nullable = false)
  private String contentType;

  @Column(name = "size_bytes", nullable = false)
  private long sizeBytes;

  @Column(nullable = false)
  private String sha256;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected StoredFile() {
    // for JPA
  }

  StoredFile(
      UUID ownerId,
      String originalName,
      String contentType,
      long sizeBytes,
      String sha256,
      Instant createdAt) {
    this.id = UUID.randomUUID();
    this.ownerId = ownerId;
    this.originalName = originalName;
    this.contentType = contentType;
    this.sizeBytes = sizeBytes;
    this.sha256 = sha256;
    this.createdAt = createdAt;
  }

  @Override
  public UUID getId() {
    return id;
  }

  UUID ownerId() {
    return ownerId;
  }

  String originalName() {
    return originalName;
  }

  String contentType() {
    return contentType;
  }

  long sizeBytes() {
    return sizeBytes;
  }

  String sha256() {
    return sha256;
  }
}
