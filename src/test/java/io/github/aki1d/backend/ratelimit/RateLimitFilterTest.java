package io.github.aki1d.backend.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class RateLimitFilterTest {

  private static final RateLimitProperties PROPERTIES =
      new RateLimitProperties(true, 100, 20, 5, 0.1);

  @Mock private RedisRateLimiter limiter;
  @Mock private FilterChain chain;

  private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
  private RateLimitFilter filter;

  @BeforeEach
  void setUp() {
    filter = new RateLimitFilter(limiter, PROPERTIES, meters);
  }

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void allowedRequestPassesThroughWithRateLimitHeaders() throws Exception {
    when(limiter.tryConsume(anyString(), anyLong(), anyDouble()))
        .thenReturn(new RedisRateLimiter.Decision(true, 41, 0));
    var request = request("/api/v1/products");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
    assertThat(response.getHeader("RateLimit-Limit")).isEqualTo("100");
    assertThat(response.getHeader("RateLimit-Remaining")).isEqualTo("41");
  }

  @Test
  void rejectedRequestGets429WithRetryAfterRoundedUpToSeconds() throws Exception {
    when(limiter.tryConsume(anyString(), anyLong(), anyDouble()))
        .thenReturn(new RedisRateLimiter.Decision(false, 0, 1_200));
    var response = new MockHttpServletResponse();

    filter.doFilter(request("/api/v1/products"), response, chain);

    verify(chain, never())
        .doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    assertThat(response.getStatus()).isEqualTo(429);
    assertThat(response.getHeader("Retry-After")).isEqualTo("2");
    assertThat(response.getContentType()).startsWith("application/problem+json");
    assertThat(meters.counter("ratelimit.rejected").count()).isEqualTo(1);
  }

  @Test
  void loginUsesTheStricterPerIpBucket() throws Exception {
    when(limiter.tryConsume(anyString(), anyLong(), anyDouble()))
        .thenReturn(new RedisRateLimiter.Decision(true, 4, 0));

    filter.doFilter(request("/api/v1/auth/login"), new MockHttpServletResponse(), chain);

    verify(limiter).tryConsume(eq("ratelimit:login:203.0.113.7"), eq(5L), eq(0.1));
  }

  @Test
  void authenticatedCallersAreLimitedPerUser() throws Exception {
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken("user-42", null, "ROLE_USER"));
    when(limiter.tryConsume(anyString(), anyLong(), anyDouble()))
        .thenReturn(new RedisRateLimiter.Decision(true, 99, 0));

    filter.doFilter(request("/api/v1/orders"), new MockHttpServletResponse(), chain);

    verify(limiter).tryConsume(eq("ratelimit:user:user-42"), eq(100L), eq(20.0));
  }

  @Test
  void failsOpenWhenRedisIsDown() throws Exception {
    when(limiter.tryConsume(anyString(), anyLong(), anyDouble()))
        .thenThrow(new RedisConnectionFailureException("connection refused"));
    var request = request("/api/v1/products");
    var response = new MockHttpServletResponse();

    filter.doFilter(request, response, chain);

    verify(chain).doFilter(request, response);
    assertThat(meters.counter("ratelimit.errors").count()).isEqualTo(1);
  }

  @Test
  void nonApiPathsAreNotLimited() throws Exception {
    filter.doFilter(request("/actuator/health"), new MockHttpServletResponse(), chain);

    verify(limiter, never()).tryConsume(anyString(), anyLong(), anyDouble());
  }

  private static MockHttpServletRequest request(String uri) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    request.setRemoteAddr("203.0.113.7");
    return request;
  }
}
