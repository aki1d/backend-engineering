package io.github.aki1d.backend.notifications;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import tools.jackson.core.JacksonException;

@Configuration(proxyBeanMethods = false)
class KafkaErrorHandlingConfig {

  private static final long RETRY_INTERVAL_MS = 500;
  private static final long MAX_RETRIES = 3;

  /**
   * Retries a failing record a few times (transient errors such as a database hiccup), then moves
   * it to a dead-letter topic so that one poison message does not block its partition forever.
   * Malformed JSON will never parse, so it goes to the dead-letter topic immediately.
   */
  @Bean
  DefaultErrorHandler kafkaErrorHandler(KafkaOperations<Object, Object> kafka) {
    DefaultErrorHandler handler =
        new DefaultErrorHandler(
            new DeadLetterPublishingRecoverer(kafka),
            new FixedBackOff(RETRY_INTERVAL_MS, MAX_RETRIES));
    handler.addNotRetryableExceptions(JacksonException.class);
    return handler;
  }
}
