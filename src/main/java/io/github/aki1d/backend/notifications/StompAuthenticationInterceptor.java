package io.github.aki1d.backend.notifications;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.stereotype.Component;

/**
 * Authenticates STOMP sessions with the same JWT as the REST API.
 *
 * <p>Browsers cannot set an {@code Authorization} header on the WebSocket handshake, and putting
 * the token in the URL leaks it into proxy and access logs. So the token travels in the STOMP
 * {@code CONNECT} frame instead, and the session's user is set from it. Subscriptions are limited
 * to the caller's own user queue, so a client cannot listen to someone else's destination.
 */
@Component
class StompAuthenticationInterceptor implements ChannelInterceptor {

  private static final String BEARER = "Bearer ";

  private final JwtDecoder jwtDecoder;
  private final JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

  StompAuthenticationInterceptor(JwtDecoder jwtDecoder) {
    this.jwtDecoder = jwtDecoder;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel channel) {
    StompHeaderAccessor accessor =
        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
    if (accessor == null) {
      return message;
    }
    if (StompCommand.CONNECT.equals(accessor.getCommand())) {
      accessor.setUser(authenticate(accessor.getFirstNativeHeader("Authorization")));
    } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
      String destination = accessor.getDestination();
      if (accessor.getUser() == null
          || destination == null
          || !destination.startsWith("/user/queue/")) {
        throw new MessagingException("Subscriptions are limited to /user/queue/**");
      }
    }
    return message;
  }

  private AbstractAuthenticationToken authenticate(String header) {
    if (header == null || !header.startsWith(BEARER)) {
      throw new MessagingException("CONNECT requires an 'Authorization: Bearer <token>' header");
    }
    try {
      return converter.convert(jwtDecoder.decode(header.substring(BEARER.length())));
    } catch (JwtException e) {
      throw new MessagingException("Invalid access token", e);
    }
  }
}
