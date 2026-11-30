package io.github.aki1d.backend.auth;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Entity
@Table(name = "users")
public class UserAccount extends AssignedIdEntity<UUID> {

  public enum Role {
    USER,
    ADMIN
  }

  @Id private UUID id;

  @Column(nullable = false)
  private String email;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Role role;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected UserAccount() {
    // for JPA
  }

  @Override
  public UUID getId() {
    return id;
  }

  public UserAccount(String email, String passwordHash, Role role, Instant createdAt) {
    this.id = UUID.randomUUID();
    this.email = normaliseEmail(email);
    this.passwordHash = passwordHash;
    this.role = role;
    this.createdAt = createdAt;
  }

  /** Emails are case-insensitive in practice; storing one canonical form keeps the index simple. */
  public static String normaliseEmail(String email) {
    return email.trim().toLowerCase(Locale.ROOT);
  }

  public UUID id() {
    return id;
  }

  public String email() {
    return email;
  }

  public String passwordHash() {
    return passwordHash;
  }

  public Role role() {
    return role;
  }

  public void changeRole(Role newRole) {
    this.role = newRole;
  }
}
