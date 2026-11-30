package io.github.aki1d.backend.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.auth.UserAccount;
import io.github.aki1d.backend.auth.UserAccountRepository;
import java.util.UUID;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Base class for tests that run the whole application against real PostgreSQL, Redis and Kafka. All
 * subclasses share one Spring context, so the application starts once for the whole suite.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(Infrastructure.class)
@ExtendWith(RequiresDocker.class)
public abstract class IntegrationTest {

  private static final String PASSWORD = "correct-horse-battery-staple";

  @Autowired protected MockMvc mvc;
  @Autowired protected UserAccountRepository users;
  @Autowired protected TransactionTemplate transactions;

  @DynamicPropertySource
  static void externalServices(DynamicPropertyRegistry registry) {
    registry.add("app.payments.base-url", Infrastructure.PAYMENT_PROVIDER::baseUrl);
  }

  protected record TestUser(UUID id, String email, String accessToken) {

    public <B extends AbstractMockHttpServletRequestBuilder<B>> B authorize(B request) {
      return request.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
    }
  }

  protected TestUser newUser() throws Exception {
    String email = "user-" + UUID.randomUUID() + "@example.com";
    String created =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(credentials(email)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    UUID id = UUID.fromString(JsonPath.read(created, "$.id"));
    return new TestUser(id, email, login(email));
  }

  protected TestUser newAdmin() throws Exception {
    TestUser user = newUser();
    transactions.executeWithoutResult(
        status -> users.findById(user.id()).orElseThrow().changeRole(UserAccount.Role.ADMIN));
    // Roles are embedded in the access token, so a fresh login is needed to get the new role.
    return new TestUser(user.id(), user.email(), login(user.email()));
  }

  protected String login(String email) throws Exception {
    String tokens =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(credentials(email)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(tokens, "$.accessToken");
  }

  protected static String credentials(String email) {
    return """
        {"email": "%s", "password": "%s"}"""
        .formatted(email, PASSWORD);
  }
}
