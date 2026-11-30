package io.github.aki1d.backend.notifications;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Development adapter: logs the email instead of delivering it. A production adapter would replace
 * it, typically selected with a Spring profile. See {@link EmailSender}.
 */
@Component
class LoggingEmailSender implements EmailSender {

  private static final Logger log = LoggerFactory.getLogger(LoggingEmailSender.class);

  @Override
  public void send(Email email) {
    // The body is not logged: in a real system it may contain personal data.
    log.info(
        "Email to user {} with subject '{}' (dedup key {})",
        email.recipientUserId(),
        email.subject(),
        email.deduplicationKey());
  }
}
