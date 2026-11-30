package io.github.aki1d.backend.payments;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Every outbound call needs explicit timeouts. Without a read timeout a hung provider holds a
 * request thread (and, worse, a pooled connection) forever.
 */
@Validated
@ConfigurationProperties("app.payments")
public record PaymentProperties(
    @NotBlank String baseUrl, @NotNull Duration connectTimeout, @NotNull Duration readTimeout) {}
