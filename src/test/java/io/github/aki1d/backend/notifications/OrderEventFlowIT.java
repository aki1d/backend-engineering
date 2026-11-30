package io.github.aki1d.backend.notifications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.jobs.Job;
import io.github.aki1d.backend.jobs.JobRepository;
import io.github.aki1d.backend.outbox.OutboxRelay;
import io.github.aki1d.backend.outbox.OutboxRepository;
import io.github.aki1d.backend.support.IntegrationTest;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.converter.SimpleMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

/**
 * End-to-end event flow: order placed, then outbox row, Kafka, consumer, deduplication, background
 * job and WebSocket push.
 */
class OrderEventFlowIT extends IntegrationTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(30);

  @LocalServerPort private int port;
  @Autowired private OutboxRepository outbox;
  @Autowired private ProcessedEventRepository processedEvents;
  @Autowired private JobRepository jobs;
  @Autowired private KafkaTemplate<String, String> kafka;

  @Test
  void placedOrderIsPublishedConsumedOnceAndPushedToTheCustomer() throws Exception {
    TestUser admin = newAdmin();
    TestUser customer = newUser();
    BlockingQueue<String> pushed = new LinkedBlockingQueue<>();
    StompSession session = connect(customer, pushed);

    String orderId = placeOrder(customer, createProduct(admin));

    String message = pushed.poll(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    assertThat(message).isNotNull();
    assertThat((String) JsonPath.read(message, "$.orderId")).isEqualTo(orderId);
    assertThat((String) JsonPath.read(message, "$.type")).isEqualTo("ORDER_PLACED");

    await()
        .atMost(TIMEOUT)
        .untilAsserted(
            () ->
                assertThat(jobs.findByType(OrderEventsListener.CONFIRMATION_JOB))
                    .filteredOn(job -> job.payload().contains(orderId))
                    .singleElement()
                    .extracting(Job::status)
                    .isEqualTo(Job.Status.SUCCEEDED));
    session.disconnect();
  }

  @Test
  void redeliveredEventIsProcessedOnlyOnce() throws Exception {
    TestUser admin = newAdmin();
    TestUser customer = newUser();
    String orderId = placeOrder(customer, createProduct(admin));
    await().atMost(TIMEOUT).until(() -> confirmationJobsFor(orderId) == 1);
    var event =
        outbox.findAll().stream()
            .filter(e -> e.aggregateId().equals(orderId))
            .findFirst()
            .orElseThrow();

    // Simulate Kafka at-least-once delivery: the same event arrives a second time.
    var duplicate = new ProducerRecord<>(OutboxRelay.TOPIC, orderId, event.payload());
    duplicate
        .headers()
        .add(OutboxRelay.EVENT_ID_HEADER, event.id().toString().getBytes(StandardCharsets.UTF_8));
    kafka.send(duplicate).get();

    // Give the consumer time to see the duplicate; the job count must stay at one.
    await()
        .pollDelay(Duration.ofSeconds(2))
        .atMost(TIMEOUT)
        .untilAsserted(() -> assertThat(confirmationJobsFor(orderId)).isEqualTo(1));
    assertThat(processedEvents.existsById(event.id())).isTrue();
  }

  @Test
  void stompConnectionWithoutTokenIsRejected() {
    WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    var future =
        client.connectAsync(
            "ws://localhost:" + port + "/ws",
            originHeaders(),
            new StompHeaders(),
            new StompSessionHandlerAdapter() {});

    await()
        .atMost(TIMEOUT)
        .until(
            () ->
                future.isCompletedExceptionally()
                    || (future.isDone() && !future.join().isConnected()));
  }

  private long confirmationJobsFor(String orderId) {
    return jobs.findByType(OrderEventsListener.CONFIRMATION_JOB).stream()
        .filter(job -> job.payload().contains(orderId))
        .count();
  }

  private StompSession connect(TestUser user, BlockingQueue<String> sink) throws Exception {
    WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
    // Passes the raw bytes through: ByteArrayMessageConverter would reject application/json.
    client.setMessageConverter(new SimpleMessageConverter());
    StompHeaders connectHeaders = new StompHeaders();
    connectHeaders.add("Authorization", "Bearer " + user.accessToken());
    StompSession session =
        client
            .connectAsync(
                "ws://localhost:" + port + "/ws",
                originHeaders(),
                connectHeaders,
                new StompSessionHandlerAdapter() {})
            .get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    session.subscribe(
        "/user" + OrderStatusNotifier.DESTINATION,
        new StompFrameHandler() {
          @Override
          public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
          }

          @Override
          public void handleFrame(StompHeaders headers, Object payload) {
            sink.add(new String((byte[]) payload, StandardCharsets.UTF_8));
          }
        });
    // SUBSCRIBE is asynchronous; a short pause avoids publishing before it is registered.
    Thread.sleep(300);
    return session;
  }

  private static WebSocketHttpHeaders originHeaders() {
    WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
    headers.setOrigin("http://localhost:5173");
    return headers;
  }

  private long createProduct(TestUser admin) throws Exception {
    String sku = "SKU-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
    String body =
        mvc.perform(
                admin
                    .authorize(post("/api/v1/products"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"sku": "%s", "name": "Item", "category": "events-it",
                         "price": 10.00, "currency": "EUR", "stock": 10}
                        """
                            .formatted(sku)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private String placeOrder(TestUser customer, long product) throws Exception {
    String body =
        mvc.perform(
                customer
                    .authorize(post("/api/v1/orders"))
                    .header("Idempotency-Key", "key-" + UUID.randomUUID())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"lines": [{"productId": %d, "quantity": 1}]}"""
                            .formatted(product)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.id");
  }
}
