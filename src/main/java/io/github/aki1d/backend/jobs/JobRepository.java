package io.github.aki1d.backend.jobs;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface JobRepository extends JpaRepository<Job, UUID> {

  /**
   * Due jobs, plus RUNNING jobs whose lease expired (their worker crashed). {@code SKIP LOCKED}
   * makes this a competing-consumers queue: concurrent workers never claim the same job, and never
   * wait for each other.
   */
  @Query(
      value =
          """
          SELECT * FROM jobs
          WHERE (status = 'PENDING' AND run_at <= :now)
             OR (status = 'RUNNING' AND locked_until < :now)
          ORDER BY run_at
          LIMIT :limit
          FOR UPDATE SKIP LOCKED
          """,
      nativeQuery = true)
  List<Job> lockDue(Instant now, int limit);

  List<Job> findByType(String type);
}
