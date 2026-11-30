package io.github.aki1d.backend.jobs;

import java.time.Duration;
import java.util.random.RandomGenerator;

/**
 * Exponential backoff with "equal jitter": half of the delay is fixed, half is random.
 *
 * <p>Without jitter, jobs that failed together (because a downstream service went down) retry
 * together and hit the recovering service in synchronized waves. The random half spreads them out;
 * the fixed half guarantees a minimum pause.
 */
public final class BackoffPolicy {

  private final Duration base;
  private final Duration max;
  private final RandomGenerator random;

  public BackoffPolicy(Duration base, Duration max, RandomGenerator random) {
    if (base.isNegative() || base.isZero() || max.compareTo(base) < 0) {
      throw new IllegalArgumentException("Require 0 < base <= max");
    }
    this.base = base;
    this.max = max;
    this.random = random;
  }

  /**
   * @param attempt number of attempts made so far, starting at 1
   */
  public Duration delayAfter(int attempt) {
    if (attempt < 1) {
      throw new IllegalArgumentException("attempt must be at least 1");
    }
    long exponent = Math.min(attempt - 1, 30);
    long cappedMillis = Math.min(max.toMillis(), base.toMillis() * (1L << exponent));
    long half = cappedMillis / 2;
    return Duration.ofMillis(half + random.nextLong(half + 1));
  }
}
