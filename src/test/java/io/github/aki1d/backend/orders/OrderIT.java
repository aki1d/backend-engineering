package io.github.aki1d.backend.orders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class OrderIT extends IntegrationTest {

  @Autowired private IdempotentOrderPlacement placement;
  @Autowired private OrderRepository orders;

  private TestUser admin;
  private TestUser customer;

  @BeforeEach
  void setUp() throws Exception {
    admin = newAdmin();
    customer = newUser();
  }

  @Test
  void placesAnOrderAtTheCurrentPriceAndTakesStock() throws Exception {
    long product = createProduct("12.50", 10);

    mvc.perform(placeOrder(customer, key(), product, 4))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("PLACED"))
        .andExpect(jsonPath("$.total").value(50.00))
        .andExpect(jsonPath("$.lines[0].unitPrice").value(12.50));

    mvc.perform(get("/api/v1/products/" + product)).andExpect(jsonPath("$.stock").value(6));
  }

  @Test
  void retryWithTheSameKeyReturnsTheOriginalOrder() throws Exception {
    long product = createProduct("5.00", 10);
    String key = key();

    String first = body(mvc.perform(placeOrder(customer, key, product, 2)).andReturn());
    mvc.perform(placeOrder(customer, key, product, 2))
        .andExpect(status().isOk())
        .andExpect(header().string(OrderController.REPLAYED, "true"))
        .andExpect(jsonPath("$.id").value((String) JsonPath.read(first, "$.id")));

    mvc.perform(get("/api/v1/products/" + product)).andExpect(jsonPath("$.stock").value(8));
  }

  @Test
  void reusingAKeyForADifferentRequestIsRejected() throws Exception {
    long product = createProduct("5.00", 10);
    String key = key();
    mvc.perform(placeOrder(customer, key, product, 1)).andExpect(status().isCreated());

    mvc.perform(placeOrder(customer, key, product, 3))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("idempotency-key-reused"));
  }

  @Test
  void requiresAnIdempotencyKey() throws Exception {
    long product = createProduct("5.00", 10);

    mvc.perform(
            customer
                .authorize(post("/api/v1/orders"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(orderJson(product, 1)))
        .andExpect(status().isBadRequest());
  }

  @Test
  void concurrentOrdersNeverOversell() throws Exception {
    int stock = 5;
    int buyers = 20;
    long product = createProduct("1.00", stock);

    List<OrderService.Placement> placed = new ArrayList<>();
    int rejected = 0;
    try (ExecutorService pool = Executors.newFixedThreadPool(buyers)) {
      List<Future<OrderService.Placement>> results = new ArrayList<>();
      for (int i = 0; i < buyers; i++) {
        String key = key();
        results.add(pool.submit(placeOne(customer.id(), key, product)));
      }
      for (Future<OrderService.Placement> result : results) {
        try {
          placed.add(result.get());
        } catch (java.util.concurrent.ExecutionException e) {
          assertThat(e.getCause()).hasMessageContaining("Only");
          rejected++;
        }
      }
    }

    assertThat(placed).hasSize(stock);
    assertThat(rejected).isEqualTo(buyers - stock);
    mvc.perform(get("/api/v1/products/" + product)).andExpect(jsonPath("$.stock").value(0));
  }

  @Test
  void concurrentRetriesWithTheSameKeyCreateOneOrder() throws Exception {
    long product = createProduct("1.00", 100);
    String key = key();
    int attempts = 8;

    List<UUID> orderIds = new ArrayList<>();
    try (ExecutorService pool = Executors.newFixedThreadPool(attempts)) {
      List<Future<OrderService.Placement>> results = new ArrayList<>();
      for (int i = 0; i < attempts; i++) {
        results.add(pool.submit(placeOne(customer.id(), key, product)));
      }
      for (Future<OrderService.Placement> result : results) {
        orderIds.add(result.get().order().id());
      }
    }

    assertThat(orderIds).hasSize(attempts).containsOnly(orderIds.getFirst());
    mvc.perform(get("/api/v1/products/" + product)).andExpect(jsonPath("$.stock").value(99));
  }

  @Test
  void cancellingReleasesStockAndCannotHappenTwice() throws Exception {
    long product = createProduct("3.00", 4);
    String order = body(mvc.perform(placeOrder(customer, key(), product, 3)).andReturn());
    String orderId = JsonPath.read(order, "$.id");

    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/cancel")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    mvc.perform(customer.authorize(post("/api/v1/orders/" + orderId + "/cancel")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("invalid-order-state"));

    mvc.perform(get("/api/v1/products/" + product)).andExpect(jsonPath("$.stock").value(4));
  }

  @Test
  void customersCannotSeeEachOthersOrders() throws Exception {
    long product = createProduct("3.00", 4);
    String order = body(mvc.perform(placeOrder(customer, key(), product, 1)).andReturn());
    String orderId = JsonPath.read(order, "$.id");
    TestUser stranger = newUser();

    mvc.perform(stranger.authorize(get("/api/v1/orders/" + orderId)))
        .andExpect(status().isNotFound());
    mvc.perform(admin.authorize(get("/api/v1/orders/" + orderId))).andExpect(status().isOk());
    mvc.perform(customer.authorize(get("/api/v1/orders")))
        .andExpect(jsonPath("$.items[0].id").value(orderId))
        .andExpect(jsonPath("$.items[0].lines").doesNotExist());
  }

  @Test
  void rejectsOrdersForMoreThanTheAvailableStock() throws Exception {
    long product = createProduct("3.00", 2);

    mvc.perform(placeOrder(customer, key(), product, 3))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("insufficient-stock"));
    assertThat(
            orders.findByCustomerId(
                customer.id(), org.springframework.data.domain.Pageable.unpaged()))
        .isEmpty();
  }

  private Callable<OrderService.Placement> placeOne(UUID customerId, String key, long product) {
    return () ->
        placement.place(
            customerId,
            key,
            new OrderDtos.PlaceOrderRequest(List.of(new OrderDtos.LineRequest(product, 1))));
  }

  private MockHttpServletRequestBuilder placeOrder(
      TestUser user, String key, long product, int quantity) {
    return user.authorize(post("/api/v1/orders"))
        .header(OrderController.IDEMPOTENCY_KEY, key)
        .contentType(MediaType.APPLICATION_JSON)
        .content(orderJson(product, quantity));
  }

  private static String orderJson(long product, int quantity) {
    return """
        {"lines": [{"productId": %d, "quantity": %d}]}"""
        .formatted(product, quantity);
  }

  private long createProduct(String price, int stock) throws Exception {
    String sku = "SKU-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
    String body =
        body(
            mvc.perform(
                    admin
                        .authorize(post("/api/v1/products"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """
                            {"sku": "%s", "name": "Item", "category": "orders-it",
                             "price": %s, "currency": "EUR", "stock": %d}
                            """
                                .formatted(sku, price, stock)))
                .andExpect(status().isCreated())
                .andReturn());
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private static String key() {
    return "key-" + UUID.randomUUID();
  }

  private static String body(org.springframework.test.web.servlet.MvcResult result)
      throws Exception {
    return result.getResponse().getContentAsString();
  }
}
