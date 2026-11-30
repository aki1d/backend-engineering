package io.github.aki1d.backend.jobs;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param lease how long a claimed job is reserved for its worker; must exceed the slowest handler,
 *     or a second worker may start the same job while the first is still running it
 */
@Validated
@ConfigurationProperties("app.jobs")
record JobsProperties(
    @Positive long pollIntervalMs, @Positive int batchSize, @NotNull Duration lease) {}
