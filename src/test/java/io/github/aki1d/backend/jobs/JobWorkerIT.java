package io.github.aki1d.backend.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.aki1d.backend.support.IntegrationTest;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@Import(JobWorkerIT.FlakyHandlerConfig.class)
class JobWorkerIT extends IntegrationTest {

  static final String FLAKY = "test-flaky";
  private static final Duration TIMEOUT = Duration.ofSeconds(60);

  /** Counts attempts per payload; fails the first two attempts of each. */
  static final Map<String, AtomicInteger> ATTEMPTS = new ConcurrentHashMap<>();

  @TestConfiguration(proxyBeanMethods = false)
  static class FlakyHandlerConfig {

    @Bean
    JobHandler flakyHandler() {
      return new JobHandler() {
        @Override
        public String type() {
          return FLAKY;
        }

        @Override
        public void handle(String payload) {
          if (ATTEMPTS.computeIfAbsent(payload, p -> new AtomicInteger()).incrementAndGet() <= 2) {
            throw new IllegalStateException("transient failure");
          }
        }
      };
    }
  }

  @Autowired private JobQueue queue;
  @Autowired private JobRepository jobs;

  @Test
  void failedJobIsRetriedWithBackoffUntilItSucceeds() {
    UUID id = transactions.execute(status -> queue.enqueue(FLAKY, UUID.randomUUID().toString()));

    await()
        .atMost(TIMEOUT)
        .untilAsserted(
            () -> {
              Job job = jobs.findById(id).orElseThrow();
              assertThat(job.status()).isEqualTo(Job.Status.SUCCEEDED);
              assertThat(job.attempts()).isEqualTo(3);
              assertThat(job.lastError()).contains("transient failure");
            });
  }

  @Test
  void jobWithoutHandlerIsBuriedImmediately() {
    UUID id = transactions.execute(status -> queue.enqueue("no-such-type", "{}"));

    await()
        .atMost(TIMEOUT)
        .untilAsserted(
            () -> assertThat(jobs.findById(id).orElseThrow().status()).isEqualTo(Job.Status.DEAD));
  }

  @Test
  void jobRunsAtMostOncePerAttemptAcrossConcurrentPolls() {
    // The worker polls on a schedule while this test also enqueues; SKIP LOCKED guarantees a job
    // is never claimed twice for the same attempt, so the attempt count equals the handler calls.
    String payload = UUID.randomUUID().toString();
    UUID id = transactions.execute(status -> queue.enqueue(FLAKY, payload));

    await()
        .atMost(TIMEOUT)
        .until(() -> jobs.findById(id).orElseThrow().status() == Job.Status.SUCCEEDED);
    assertThat(ATTEMPTS.get(payload)).hasValue(jobs.findById(id).orElseThrow().attempts());
  }
}
