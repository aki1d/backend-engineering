package io.github.aki1d.backend.notifications;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

  private final StompAuthenticationInterceptor authenticationInterceptor;
  private final String[] allowedOrigins;

  WebSocketConfig(
      StompAuthenticationInterceptor authenticationInterceptor,
      @Value("${app.websocket.allowed-origins:http://localhost:5173}") String[] allowedOrigins) {
    this.authenticationInterceptor = authenticationInterceptor;
    this.allowedOrigins = allowedOrigins.clone();
  }

  @Override
  public void registerStompEndpoints(StompEndpointRegistry registry) {
    // Browsers send an Origin header on WebSocket handshakes; checking it prevents cross-site
    // WebSocket hijacking from other web pages.
    registry.addEndpoint("/ws").setAllowedOrigins(allowedOrigins);
  }

  @Override
  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.enableSimpleBroker("/queue");
    registry.setUserDestinationPrefix("/user");
    // Clients never send application messages in this design; only the server publishes.
    registry.setApplicationDestinationPrefixes("/app");
  }

  @Override
  public void configureClientInboundChannel(ChannelRegistration registration) {
    registration.interceptors(authenticationInterceptor);
  }
}
