package io.github.aki1d.backend.notifications;

import java.util.UUID;

/**
 * Port for outgoing email. The application ships with {@link LoggingEmailSender}, which writes
 * emails to the log so the flow can be followed locally without an SMTP account. A real adapter
 * (SMTP via {@code JavaMailSender}, or a provider API) implements this interface and replaces it.
 */
public interface EmailSender {

  record Email(UUID recipientUserId, String subject, String body, String deduplicationKey) {}

  void send(Email email);
}
