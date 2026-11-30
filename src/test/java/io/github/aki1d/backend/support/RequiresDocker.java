package io.github.aki1d.backend.support;

import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.testcontainers.DockerClientFactory;

/**
 * Skips integration tests on machines without Docker, so {@code ./mvnw verify} still runs the unit
 * and web-slice tests there. CI has Docker and additionally fails the build if any test was
 * skipped, so integration tests cannot silently stop running.
 */
public final class RequiresDocker implements ExecutionCondition {

  @Override
  public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
    return DockerClientFactory.instance().isDockerAvailable()
        ? ConditionEvaluationResult.enabled("Docker is available")
        : ConditionEvaluationResult.disabled("Docker is not available");
  }
}
