package io.github.aki1d.backend.jobs;

import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "jobs")
public class Job extends AssignedIdEntity<UUID> {

  public enum Status {
    PENDING,
    RUNNING,
    SUCCEEDED,
    /** Failed {@code maxAttempts} times; needs a human or a fix and a manual re-run. */
    DEAD
  }

  private static final int MAX_ERROR_LENGTH = 1000;

  @Id private UUID id;

  @Column(nullable = false)
  private String type;

  @Column(nullable = false)
  private String payload;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private Status status;

  @Column(nullable = false)
  private int attempts;

  @Column(name = "max_attempts", nullable = false)
  private int maxAttempts;

  @Column(name = "run_at", nullable = false)
  private Instant runAt;

  @Column(name = "locked_until")
  private Instant lockedUntil;

  @Column(name = "last_error")
  private String lastError;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  protected Job() {
    // for JPA
  }

  Job(String type, String payload, int maxAttempts, Instant now) {
    this.id = UUID.randomUUID();
    this.type = type;
    this.payload = payload;
    this.maxAttempts = maxAttempts;
    this.status = Status.PENDING;
    this.runAt = now;
    this.createdAt = now;
  }

  @Override
  public UUID getId() {
    return id;
  }

  /**
   * Takes a lease: the job is ours until {@code lockedUntil}. If this worker dies, the lease
   * expires and another worker picks the job up again, so no job is stuck in RUNNING forever.
   */
  void claim(Instant now, Duration lease) {
    status = Status.RUNNING;
    attempts++;
    lockedUntil = now.plus(lease);
  }

  void succeed(Instant now) {
    status = Status.SUCCEEDED;
    lockedUntil = null;
    finishedAt = now;
  }

  void fail(String error, Instant now, Duration retryDelay) {
    lastError =
        error == null ? null : error.substring(0, Math.min(error.length(), MAX_ERROR_LENGTH));
    lockedUntil = null;
    if (attempts >= maxAttempts) {
      status = Status.DEAD;
      finishedAt = now;
    } else {
      status = Status.PENDING;
      runAt = now.plus(retryDelay);
    }
  }

  void bury(String error, Instant now) {
    lastError = error;
    lockedUntil = null;
    status = Status.DEAD;
    finishedAt = now;
  }

  public String type() {
    return type;
  }

  public String payload() {
    return payload;
  }

  public Status status() {
    return status;
  }

  public int attempts() {
    return attempts;
  }

  public String lastError() {
    return lastError;
  }

  public Instant runAt() {
    return runAt;
  }
}
