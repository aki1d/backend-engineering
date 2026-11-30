package io.github.aki1d.backend.outbox;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

  /**
   * {@code SKIP LOCKED} lets several application instances relay in parallel: each one takes a
   * different batch of rows instead of waiting for, or double-publishing, rows another instance
   * holds.
   */
  @Query(
      value =
          """
          SELECT * FROM outbox_events
          WHERE published_at IS NULL AND next_attempt_at <= :now
          ORDER BY created_at
          LIMIT :limit
          FOR UPDATE SKIP LOCKED
          """,
      nativeQuery = true)
  List<OutboxEvent> lockPublishable(Instant now, int limit);

  long countByPublishedAtIsNull();
}
