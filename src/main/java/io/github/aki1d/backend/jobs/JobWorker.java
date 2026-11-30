package io.github.aki1d.backend.jobs;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Polls the jobs table and runs due jobs.
 *
 * <p>Three short transactions per job instead of one long one: claim (lock and mark RUNNING), run
 * the handler with no transaction open, record the outcome. A handler that sends an email or calls
 * an API therefore never holds row locks or a pooled connection while it waits.
 */
@Component
class JobWorker {

  private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

  private final JobRepository jobs;
  private final Map<String, JobHandler> handlers;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final MeterRegistry meters;
  private final int batchSize;
  private final Duration lease;
  private final BackoffPolicy backoff =
      new BackoffPolicy(
          Duration.ofSeconds(2), Duration.ofMinutes(10), RandomGenerator.getDefault());

  JobWorker(
      JobRepository jobs,
      List<JobHandler> handlers,
      TransactionTemplate transactions,
      Clock clock,
      MeterRegistry meters,
      JobsProperties properties) {
    this.jobs = jobs;
    // Fails at startup if two handlers claim the same type.
    this.handlers =
        handlers.stream()
            .collect(Collectors.toUnmodifiableMap(JobHandler::type, Function.identity()));
    this.transactions = transactions;
    this.clock = clock;
    this.meters = meters;
    this.batchSize = properties.batchSize();
    this.lease = properties.lease();
  }

  @Scheduled(fixedDelayString = "${app.jobs.poll-interval-ms}")
  void runDueJobs() {
    List<Job> claimed = transactions.execute(status -> claimBatch());
    if (claimed != null) {
      claimed.forEach(this::run);
    }
  }

  private List<Job> claimBatch() {
    List<Job> due = jobs.lockDue(clock.instant(), batchSize);
    due.forEach(job -> job.claim(clock.instant(), lease));
    return due;
  }

  private void run(Job job) {
    JobHandler handler = handlers.get(job.type());
    if (handler == null) {
      record(job.getId(), j -> j.bury("No handler for job type " + j.type(), clock.instant()));
      meters.counter("jobs.completed", "type", job.type(), "outcome", "no-handler").increment();
      return;
    }
    try {
      handler.handle(job.payload());
      record(job.getId(), j -> j.succeed(clock.instant()));
      meters.counter("jobs.completed", "type", job.type(), "outcome", "success").increment();
    } catch (RuntimeException e) {
      log.warn(
          "Job {} of type {} failed on attempt {}", job.getId(), job.type(), job.attempts(), e);
      record(
          job.getId(),
          j -> j.fail(e.toString(), clock.instant(), backoff.delayAfter(j.attempts())));
      meters.counter("jobs.completed", "type", job.type(), "outcome", "failure").increment();
    }
  }

  private void record(UUID jobId, Consumer<Job> outcome) {
    transactions.executeWithoutResult(status -> jobs.findById(jobId).ifPresent(outcome));
  }
}
