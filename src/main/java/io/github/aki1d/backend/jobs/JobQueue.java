package io.github.aki1d.backend.jobs;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enqueues jobs. Because the queue is a database table, enqueuing joins the caller's transaction: a
 * job is created if and only if the business change that needs it commits.
 */
@Component
public class JobQueue {

  public static final int DEFAULT_MAX_ATTEMPTS = 5;

  private final JobRepository jobs;
  private final Clock clock;

  JobQueue(JobRepository jobs, Clock clock) {
    this.jobs = jobs;
    this.clock = clock;
  }

  @Transactional
  public UUID enqueue(String type, String payload) {
    return jobs.save(new Job(type, payload, DEFAULT_MAX_ATTEMPTS, clock.instant())).getId();
  }
}
