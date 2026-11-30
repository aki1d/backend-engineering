package io.github.aki1d.backend.ratelimit;

import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Distributed token-bucket rate limiter. All application instances share one bucket per key in
 * Redis, so the limit holds no matter which instance a request lands on.
 */
@Component
public class RedisRateLimiter {

  private static final double MILLIS_PER_SECOND = 1000.0;

  @SuppressWarnings({"unchecked", "rawtypes"}) // Redis returns a list of Long for this script
  private static final RedisScript<List<Long>> TOKEN_BUCKET =
      (RedisScript) RedisScript.of(new ClassPathResource("ratelimit/token_bucket.lua"), List.class);

  private final StringRedisTemplate redis;

  public RedisRateLimiter(StringRedisTemplate redis) {
    this.redis = redis;
  }

  public Decision tryConsume(String key, long capacity, double refillPerSecond) {
    List<Long> result =
        redis.execute(
            TOKEN_BUCKET,
            List.of(key),
            Long.toString(capacity),
            Double.toString(refillPerSecond / MILLIS_PER_SECOND));
    if (result == null || result.size() != 3) {
      throw new IllegalStateException("Unexpected rate limiter response: " + result);
    }
    return new Decision(result.get(0) == 1L, result.get(1), result.get(2));
  }

  public record Decision(boolean allowed, long remaining, long retryAfterMillis) {}
}
