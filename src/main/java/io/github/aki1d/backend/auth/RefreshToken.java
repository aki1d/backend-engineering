package io.github.aki1d.backend.auth;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * One issued refresh token. Tokens are single-use: each refresh marks the presented token as used
 * and issues a new one in the same family. Presenting an already-used token means it was stolen (or
 * replayed), so the whole family is revoked. This is refresh token rotation with reuse detection,
 * as recommended by the OAuth 2.0 Security Best Current Practice (RFC 9700).
 */
@Entity
@Table(name = "refresh_tokens")
public class RefreshToken extends AssignedIdEntity<UUID> {

  @Id private UUID id;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(name = "token_hash", nullable = false)
  private String tokenHash;

  @Column(name = "family_id", nullable = false)
  private UUID familyId;

  @Column(name = "expires_at", nullable = false)
  private Instant expiresAt;

  @Column(name = "used_at")
  private Instant usedAt;

  @Column(name = "revoked_at")
  private Instant revokedAt;

  protected RefreshToken() {
    // for JPA
  }

  @Override
  public UUID getId() {
    return id;
  }

  RefreshToken(UUID userId, String tokenHash, UUID familyId, Instant expiresAt) {
    this.id = UUID.randomUUID();
    this.userId = userId;
    this.tokenHash = tokenHash;
    this.familyId = familyId;
    this.expiresAt = expiresAt;
  }

  UUID userId() {
    return userId;
  }

  UUID familyId() {
    return familyId;
  }

  boolean isUsable(Instant now) {
    return usedAt == null && revokedAt == null && now.isBefore(expiresAt);
  }

  boolean wasAlreadyUsed() {
    return usedAt != null;
  }

  void markUsed(Instant now) {
    this.usedAt = now;
  }
}
