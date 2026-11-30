package io.github.aki1d.backend.ratelimit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.aki1d.backend.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** Uses its own Spring context because the limits differ from the other tests. */
@TestPropertySource(
    properties = {
      "app.rate-limit.login-capacity=3",
      "app.rate-limit.login-refill-per-second=0.01",
      "app.rate-limit.default-capacity=5",
      "app.rate-limit.default-refill-per-second=0.01"
    })
class RateLimitIT extends IntegrationTest {

  @Autowired private StringRedisTemplate redis;

  @Test
  void loginIsLimitedPerClientWithRetryAfter() throws Exception {
    redis.delete("ratelimit:login:127.0.0.1");
    String body = credentials("nobody-" + UUID.randomUUID() + "@example.com");

    for (int i = 0; i < 3; i++) {
      mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isUnauthorized());
    }
    mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(jsonPath("$.code").value("rate-limited"));
  }

  @Test
  void authenticatedCallersHaveTheirOwnBucket() throws Exception {
    redis.delete("ratelimit:ip:127.0.0.1");
    // Each user gets a fresh bucket, independent of the shared per-IP bucket.
    TestUser first = newUserBypassingLimits();
    TestUser second = newUserBypassingLimits();

    for (int i = 0; i < 5; i++) {
      mvc.perform(first.authorize(get("/api/v1/auth/me")))
          .andExpect(status().isOk())
          .andExpect(header().exists("RateLimit-Remaining"));
    }
    mvc.perform(first.authorize(get("/api/v1/auth/me"))).andExpect(status().isTooManyRequests());
    mvc.perform(second.authorize(get("/api/v1/auth/me"))).andExpect(status().isOk());
  }

  /** Registration and login also count against the per-IP buckets; clear them per user. */
  private TestUser newUserBypassingLimits() throws Exception {
    redis.delete(java.util.List.of("ratelimit:ip:127.0.0.1", "ratelimit:login:127.0.0.1"));
    TestUser user = newUser();
    redis.delete(java.util.List.of("ratelimit:ip:127.0.0.1", "ratelimit:login:127.0.0.1"));
    return user;
  }
}
