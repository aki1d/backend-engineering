package io.github.aki1d.backend.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BackoffPolicyTest {

  private final BackoffPolicy policy =
      new BackoffPolicy(Duration.ofSeconds(2), Duration.ofMinutes(1), new SplittableRandom(7));

  @ParameterizedTest(name = "attempt {0}: delay in [{1}, {2}] ms")
  @CsvSource({
    "1, 1000, 2000",
    "2, 2000, 4000",
    "3, 4000, 8000",
    "6, 30000, 60000",
    "50, 30000, 60000"
  })
  void delayDoublesPerAttemptWithinJitterBoundsAndIsCapped(int attempt, long min, long max) {
    for (int i = 0; i < 200; i++) {
      assertThat(policy.delayAfter(attempt).toMillis()).isBetween(min, max);
    }
  }

  @Test
  void jitterSpreadsDelaysOfSimultaneousFailures() {
    long distinct =
        java.util.stream.IntStream.range(0, 100)
            .mapToLong(i -> policy.delayAfter(4).toMillis())
            .distinct()
            .count();

    assertThat(distinct).isGreaterThan(50);
  }

  @Test
  void rejectsInvalidConfiguration() {
    assertThatThrownBy(
            () -> new BackoffPolicy(Duration.ZERO, Duration.ofSeconds(1), new SplittableRandom()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> policy.delayAfter(0)).isInstanceOf(IllegalArgumentException.class);
  }
}
