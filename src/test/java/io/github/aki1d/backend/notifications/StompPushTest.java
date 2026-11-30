package io.github.aki1d.backend.notifications;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * The WebSocket push path in isolation: a real server, a real STOMP client and JWT authentication
 * on CONNECT, without database or Kafka. Runs anywhere, no Docker needed.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = StompPushTest.App.class,
    properties = {
      "app.jwt.secret=stomp-test-secret-with-at-least-thirty-two-bytes",
      "app.jwt.issuer=backend-engineering",
      "app.jwt.access-token-ttl=15m",
      "app.jwt.refresh-token-ttl=1d",
      "spring.autoconfigure.exclude="
          + "org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration,"
          + "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration,"
          + "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration"
    })
class StompPushTest {

  @SpringBootConfiguration
  @EnableAutoConfiguration
  @org.springframework.boot.context.properties.EnableConfigurationProperties(
      io.github.aki1d.backend.security.JwtProperties.class)
  @Import({
    WebSocketConfig.class,
    StompAuthenticationInterceptor.class,
    OrderStatusNotifier.class,
    StompPushTest.JwtBeans.class
  })
  static class App {
    @Bean
    SecurityFilterChain permitAll(HttpSecurity http) throws Exception {
      return http.authorizeHttpRequests(a -> a.anyRequest().permitAll()).build();
    }
  }

  /** Reuses the production JWT configuration through a public bridge in the test tree. */
  @Import(io.github.aki1d.backend.security.JwtTestBeans.class)
  static class JwtBeans {}

  @LocalServerPort private int port;
  @Autowired private OrderStatusNotifier notifier;
  @Autowired private JwtEncoder jwtEncoder;

  @Test
  void pushesOrderUpdatesOnlyToTheOwningUser() throws Exception {
    UUID alice = UUID.randomUUID();
    UUID bob = UUID.randomUUID();
    BlockingQueue<String> aliceInbox = new LinkedBlockingQueue<>();
    BlockingQueue<String> bobInbox = new LinkedBlockingQueue<>();
    StompSession aliceSession = connect(alice, aliceInbox);
    StompSession bobSession = connect(bob, bobInbox);
    UUID orderId = UUID.randomUUID();

    notifier.publish(
        new OrderNotification(
            UUID.randomUUID(),
            "ORDER_PLACED",
            orderId,
            alice,
            "PLACED",
            new BigDecimal("10.00"),
            "EUR",
            Instant.now()));

    String received = aliceInbox.poll(10, TimeUnit.SECONDS);
    assertThat(received).isNotNull();
    assertThat((String) JsonPath.read(received, "$.orderId")).isEqualTo(orderId.toString());
    assertThat(bobInbox.poll(500, TimeUnit.MILLISECONDS)).isNull();
    aliceSession.disconnect();
    bobSession.disconnect();
  }

  private StompSession connect(UUID user, BlockingQueue<String> inbox) throws Exception {
    WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    // Passes the raw bytes through: ByteArrayMessageConverter would reject application/json.
    client.setMessageConverter(new SimpleMessageConverter());
    WebSocketHttpHeaders handshake = new WebSocketHttpHeaders();
    handshake.setOrigin("http://localhost:5173");
    StompHeaders connect = new StompHeaders();
    connect.add("Authorization", "Bearer " + token(user));
    StompSession session =
        client
            .connectAsync(
                "ws://localhost:" + port + "/ws",
                handshake,
                connect,
                new StompSessionHandlerAdapter() {})
            .get(10, TimeUnit.SECONDS);
    StompSession.Receiptable subscription =
        session.subscribe(
            "/user" + OrderStatusNotifier.DESTINATION,
            new StompFrameHandler() {
              @Override
              public Type getPayloadType(StompHeaders headers) {
                return byte[].class;
              }

              @Override
              public void handleFrame(StompHeaders headers, Object payload) {
                inbox.add(new String((byte[]) payload, StandardCharsets.UTF_8));
              }
            });
    assertThat(subscription).isNotNull();
    // SUBSCRIBE is processed asynchronously by the server.
    Thread.sleep(300);
    return session;
  }

  private String token(UUID user) {
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer("backend-engineering")
            .subject(user.toString())
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .claim("roles", List.of("USER"))
            .build();
    return jwtEncoder
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }
}
