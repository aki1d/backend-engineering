package io.github.aki1d.backend.ratelimit;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Token bucket settings. {@code capacity} is the allowed burst; {@code refillPerSecond} is the
 * sustained rate. Login has its own, much stricter bucket per client IP to slow down credential
 * stuffing.
 */
@Validated
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(
    boolean enabled,
    @Positive long defaultCapacity,
    @Positive double defaultRefillPerSecond,
    @Positive long loginCapacity,
    @Positive double loginRefillPerSecond) {}
