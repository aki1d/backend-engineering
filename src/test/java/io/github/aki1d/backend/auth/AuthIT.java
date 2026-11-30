package io.github.aki1d.backend.auth;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.aki1d.backend.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

class AuthIT extends IntegrationTest {

  @Test
  void registeredUserCanLogInAndReadOwnProfile() throws Exception {
    TestUser user = newUser();

    mvc.perform(user.authorize(get("/api/v1/auth/me")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value(user.email()))
        .andExpect(jsonPath("$.role").value("USER"))
        .andExpect(jsonPath("$.passwordHash").doesNotExist());
  }

  @Test
  void emailsAreCaseInsensitiveAndUnique() throws Exception {
    TestUser user = newUser();

    mvc.perform(
            post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(credentials(user.email().toUpperCase())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("email-taken"));
  }

  @Test
  void rejectsShortPasswordsWithAProblemResponse() throws Exception {
    mvc.perform(
            post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"short@example.com\", \"password\": \"too-short\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsString("problem+json")));
  }

  @Test
  void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
    TestUser user = newUser();

    for (String body :
        new String[] {
          "{\"email\": \"%s\", \"password\": \"wrong-password-123\"}".formatted(user.email()),
          "{\"email\": \"nobody-%s@example.com\", \"password\": \"x\"}".formatted(UUID.randomUUID())
        }) {
      mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isUnauthorized())
          .andExpect(jsonPath("$.code").value("invalid-credentials"));
    }
  }

  @Test
  void refreshRotatesTokensAndReuseRevokesTheWholeFamily() throws Exception {
    TestUser user = newUser();
    String first = refreshTokenFromLogin(user.email());

    String second = refresh(first);
    // Replaying the consumed token looks like theft: it fails, and so does the latest token.
    mvc.perform(refreshRequest(first)).andExpect(status().isUnauthorized());
    mvc.perform(refreshRequest(second))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("invalid-refresh-token"));
  }

  @Test
  void logoutRevokesTheRefreshToken() throws Exception {
    TestUser user = newUser();
    String token = refreshTokenFromLogin(user.email());

    mvc.perform(
            post("/api/v1/auth/logout")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\": \"%s\"}".formatted(token)))
        .andExpect(status().isNoContent());

    mvc.perform(refreshRequest(token)).andExpect(status().isUnauthorized());
  }

  @Test
  void protectedEndpointsRequireAValidToken() throws Exception {
    mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void onlyAdminsCanChangeRoles() throws Exception {
    TestUser user = newUser();
    TestUser admin = newAdmin();
    String body = "{\"role\": \"ADMIN\"}";

    mvc.perform(
            user.authorize(put("/api/v1/admin/users/" + user.id() + "/role"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isForbidden());

    mvc.perform(
            admin
                .authorize(put("/api/v1/admin/users/" + user.id() + "/role"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.role").value("ADMIN"));
  }

  private String refreshTokenFromLogin(String email) throws Exception {
    String body =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(credentials(email)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.refreshToken");
  }

  private String refresh(String token) throws Exception {
    String body =
        mvc.perform(refreshRequest(token))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return JsonPath.read(body, "$.refreshToken");
  }

  private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
      refreshRequest(String token) {
    return post("/api/v1/auth/refresh")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"refreshToken\": \"%s\"}".formatted(token));
  }
}
