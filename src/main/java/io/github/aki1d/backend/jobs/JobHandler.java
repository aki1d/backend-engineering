package io.github.aki1d.backend.jobs;

/**
 * Executes one job type. Jobs are delivered <b>at least once</b> (a worker can crash after the work
 * but before recording success), so implementations must be idempotent.
 */
public interface JobHandler {

  String type();

  /** Throwing marks the attempt as failed; the job is retried with backoff. */
  void handle(String payload);
}
