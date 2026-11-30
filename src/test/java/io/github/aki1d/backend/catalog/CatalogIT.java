package io.github.aki1d.backend.catalog;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class CatalogIT extends IntegrationTest {

  private TestUser admin;
  private String category;

  @BeforeEach
  void setUp() throws Exception {
    admin = newAdmin();
    // A category unique to this test run isolates it from products created by other tests.
    category = "cat-" + UUID.randomUUID().toString().substring(0, 8);
  }

  @Test
  void filtersSortsAndPaginates() throws Exception {
    createProduct("Desk Lamp", "39.90", 10);
    createProduct("Desk Chair", "149.00", 0);
    createProduct("Desk Mat", "19.50", 3);
    createProduct("Bookshelf", "89.00", 7);

    mvc.perform(
            get("/api/v1/products")
                .param("category", category)
                .param("q", "desk")
                .param("inStock", "true")
                .param("sort", "price,desc"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[*].name", contains("Desk Lamp", "Desk Mat")))
        .andExpect(jsonPath("$.totalItems").value(2));

    mvc.perform(
            get("/api/v1/products")
                .param("category", category)
                .param("maxPrice", "90")
                .param("size", "1")
                .param("page", "2")
                .param("sort", "price"))
        // Mat 19.50, Lamp 39.90, Bookshelf 89.00 -> the third page holds the bookshelf.
        .andExpect(jsonPath("$.items[0].name").value("Bookshelf"))
        .andExpect(jsonPath("$.totalPages").value(3))
        .andExpect(jsonPath("$.hasNext").value(false));
  }

  @Test
  void likeWildcardsInTheSearchTermAreMatchedLiterally() throws Exception {
    createProduct("100% Cotton Towel", "9.99", 5);
    createProduct("Cotton Towel", "7.99", 5);

    mvc.perform(get("/api/v1/products").param("category", category).param("q", "100%"))
        .andExpect(jsonPath("$.items", hasSize(1)));
  }

  @Test
  void rejectsUnknownSortFieldsAndOversizedPages() throws Exception {
    mvc.perform(get("/api/v1/products").param("sort", "passwordHash"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("invalid-sort"));
    mvc.perform(get("/api/v1/products").param("size", "1000")).andExpect(status().isBadRequest());
  }

  @Test
  void versionOneIsDeprecatedAndVersionTwoUsesTheNewRepresentation() throws Exception {
    long id = createProduct("Monitor", "199.99", 2);

    mvc.perform(get("/api/v1/products/" + id))
        .andExpect(header().exists("Deprecation"))
        .andExpect(header().exists("Sunset"))
        .andExpect(jsonPath("$.price").value(199.99))
        .andExpect(jsonPath("$.stock").value(2));

    mvc.perform(get("/api/v2/products/" + id))
        .andExpect(header().doesNotExist("Deprecation"))
        .andExpect(jsonPath("$.price.amount").value("199.99"))
        .andExpect(jsonPath("$.price.currency").value("EUR"))
        .andExpect(jsonPath("$.availability").value("LOW_STOCK"))
        .andExpect(jsonPath("$.stock").doesNotExist());
  }

  @Test
  void conditionalUpdatePreventsLostUpdates() throws Exception {
    long id = createProduct("Keyboard", "59.00", 5);
    String etag =
        mvc.perform(get("/api/v1/products/" + id)).andReturn().getResponse().getHeader("ETag");

    mvc.perform(update(id, etag, "Mechanical Keyboard")).andExpect(status().isOk());
    // A second writer still holding the old ETag must not overwrite the first change.
    mvc.perform(update(id, etag, "Silent Keyboard"))
        .andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("version-mismatch"));
    mvc.perform(update(id, null, "No Precondition")).andExpect(status().isPreconditionRequired());
  }

  @Test
  void cachedProductIsEvictedOnUpdate() throws Exception {
    long id = createProduct("Webcam", "49.00", 5);
    String etag =
        mvc.perform(get("/api/v1/products/" + id)).andReturn().getResponse().getHeader("ETag");

    mvc.perform(update(id, etag, "4K Webcam")).andExpect(status().isOk());

    mvc.perform(get("/api/v1/products/" + id)).andExpect(jsonPath("$.name").value("4K Webcam"));
  }

  @Test
  void onlyAdminsCanCreateProducts() throws Exception {
    TestUser user = newUser();

    mvc.perform(
            user.authorize(post("/api/v1/products"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productJson("Hacked", "1.00", 1)))
        .andExpect(status().isForbidden());
  }

  private long createProduct(String name, String price, int stock) throws Exception {
    String body =
        mvc.perform(
                admin
                    .authorize(post("/api/v1/products"))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(productJson(name, price, stock)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private String productJson(String name, String price, int stock) {
    String sku = "SKU-" + UUID.randomUUID().toString().substring(0, 13).toUpperCase();
    return """
        {"sku": "%s", "name": "%s", "category": "%s", "price": %s, "currency": "EUR", "stock": %d}
        """
        .formatted(sku, name, category, price, stock);
  }

  private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder update(
      long id, String etag, String name) {
    var request =
        admin
            .authorize(put("/api/v1/products/" + id))
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"name": "%s", "category": "%s", "price": 59.00, "active": true}
                """
                    .formatted(name, category));
    return etag == null ? request : request.header(HttpHeaders.IF_MATCH, etag);
  }
}
