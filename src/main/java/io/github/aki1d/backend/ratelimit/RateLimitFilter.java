package io.github.aki1d.backend.ratelimit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applies the token bucket to every {@code /api} request.
 *
 * <p>Keys: the stricter login bucket is per client IP; other requests use the authenticated user
 * when there is one, otherwise the client IP. Behind a reverse proxy the client IP is only correct
 * if forwarded headers are trusted explicitly ({@code server.forward-headers-strategy}); trusting
 * raw {@code X-Forwarded-For} would let any client choose its own bucket.
 *
 * <p><b>Fail-open:</b> if Redis is unreachable the request is allowed and a metric is incremented.
 * Rate limiting protects capacity, and taking the whole API down because the limiter is down would
 * be worse than briefly not limiting. A security-critical limit (e.g. one-time codes) should fail
 * closed instead.
 */
public final class RateLimitFilter extends OncePerRequestFilter {

  private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);
  private static final String LOGIN_PATH = "/api/v1/auth/login";
  private static final long MILLIS_PER_SECOND = 1000;

  private final RedisRateLimiter limiter;
  private final RateLimitProperties properties;
  private final Counter rejected;
  private final Counter limiterErrors;

  public RateLimitFilter(
      RedisRateLimiter limiter, RateLimitProperties properties, MeterRegistry meterRegistry) {
    this.limiter = limiter;
    this.properties = properties;
    this.rejected = meterRegistry.counter("ratelimit.rejected");
    this.limiterErrors = meterRegistry.counter("ratelimit.errors");
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !properties.enabled() || !request.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    boolean login = LOGIN_PATH.equals(request.getRequestURI());
    long capacity = login ? properties.loginCapacity() : properties.defaultCapacity();
    double refill = login ? properties.loginRefillPerSecond() : properties.defaultRefillPerSecond();

    RedisRateLimiter.Decision decision;
    try {
      decision = limiter.tryConsume(bucketKey(request, login), capacity, refill);
    } catch (RuntimeException e) {
      limiterErrors.increment();
      log.warn("Rate limiter unavailable, allowing request", e);
      chain.doFilter(request, response);
      return;
    }

    response.setHeader("RateLimit-Limit", Long.toString(capacity));
    response.setHeader("RateLimit-Remaining", Long.toString(decision.remaining()));
    if (decision.allowed()) {
      chain.doFilter(request, response);
      return;
    }
    rejected.increment();
    long retryAfterSeconds =
        Math.max(1, Math.ceilDiv(decision.retryAfterMillis(), MILLIS_PER_SECOND));
    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
    response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response
        .getWriter()
        .write(
            """
            {"type":"https://errors.backend-engineering.dev/rate-limited","title":"Too Many Requests",\
            "status":429,"code":"rate-limited","detail":"Rate limit exceeded. Retry later."}""");
  }

  private static String bucketKey(HttpServletRequest request, boolean login) {
    if (login) {
      return "ratelimit:login:" + request.getRemoteAddr();
    }
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.isAuthenticated() && auth.getName() != null) {
      return "ratelimit:user:" + auth.getName();
    }
    return "ratelimit:ip:" + request.getRemoteAddr();
  }
}
