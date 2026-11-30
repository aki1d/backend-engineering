package io.github.aki1d.backend.catalog;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.aki1d.backend.ratelimit.RateLimitProperties;
import io.github.aki1d.backend.ratelimit.RedisRateLimiter;
import io.github.aki1d.backend.security.SecurityConfig;
import io.github.aki1d.backend.shared.ApiException;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Web layer only: request binding, validation, error format, security rules and headers. The
 * service is mocked, so this runs in milliseconds without a database.
 */
@WebMvcTest({ProductController.class, ProductV2Controller.class})
@Import({SecurityConfig.class, ProductControllerTest.Support.class})
@TestPropertySource(properties = "app.rate-limit.enabled=false")
class ProductControllerTest {

  @TestConfiguration(proxyBeanMethods = false)
  @EnableConfigurationProperties(RateLimitProperties.class)
  static class Support {
    @Bean
    MeterRegistry meterRegistry() {
      return new SimpleMeterRegistry();
    }
  }

  private static final ProductView LAMP =
      new ProductView(7, "LAMP-1", "Desk Lamp", "lighting", new BigDecimal("39.90"), "EUR", 3, 4);

  @Autowired private MockMvc mvc;
  @MockitoBean private ProductService service;
  @MockitoBean private RedisRateLimiter rateLimiter;
  @MockitoBean private JwtDecoder jwtDecoder;

  @Test
  void getReturnsETagAndDeprecationHeadersForVersionOne() throws Exception {
    when(service.get(7)).thenReturn(LAMP);

    mvc.perform(get("/api/v1/products/7"))
        .andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"4\""))
        .andExpect(header().string("Deprecation", "@1798761600"))
        .andExpect(header().string("Link", "</api/v2/products>; rel=\"successor-version\""))
        .andExpect(jsonPath("$.stock").value(3));
  }

  @Test
  void versionTwoHidesStockAndSerialisesPriceAsString() throws Exception {
    when(service.get(7)).thenReturn(LAMP);

    mvc.perform(get("/api/v2/products/7"))
        .andExpect(jsonPath("$.price.amount").value("39.90"))
        .andExpect(jsonPath("$.availability").value("LOW_STOCK"))
        .andExpect(jsonPath("$.stock").doesNotExist());
  }

  @Test
  void notFoundIsAProblemResponse() throws Exception {
    when(service.get(99)).thenThrow(ApiException.notFound("Product", 99));

    mvc.perform(get("/api/v1/products/99"))
        .andExpect(status().isNotFound())
        .andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.code").value("not-found"))
        .andExpect(jsonPath("$.type").value("https://errors.backend-engineering.dev/not-found"));
  }

  @Test
  void writesRequireAuthenticationAndTheAdminRole() throws Exception {
    String body =
        """
        {"sku": "LAMP-2", "name": "Lamp", "category": "lighting", "price": 10, "currency": "EUR",
         "stock": 1}""";

    mvc.perform(post("/api/v1/products").contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/v1/products")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isForbidden());
    verify(service, never()).create(any());
  }

  @Test
  void invalidBodyIsRejectedBeforeReachingTheService() throws Exception {
    mvc.perform(
            post("/api/v1/products")
                .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"sku": "lower case!", "name": "", "category": "x", "price": -1,
                     "currency": "euro", "stock": -5}"""))
        .andExpect(status().isBadRequest());
    verify(service, never()).create(any());
  }

  @Test
  void updateRequiresIfMatchAndPassesTheParsedVersion() throws Exception {
    String body =
        "{\"name\": \"Lamp\", \"category\": \"lighting\", \"price\": 10, \"active\": true}";
    var admin = jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));

    mvc.perform(
            put("/api/v1/products/7")
                .with(admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isPreconditionRequired());

    when(service.update(eq(7L), eq(4L), any())).thenReturn(LAMP);
    mvc.perform(
            put("/api/v1/products/7")
                .with(admin)
                .header("If-Match", "\"4\"")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());
    verify(service).update(eq(7L), eq(4L), any());
  }

  @Test
  void rejectsSortingByNonWhitelistedFields() throws Exception {
    mvc.perform(get("/api/v1/products").param("sort", "stock,desc"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("invalid-sort"));
    verify(service, never()).search(any(), any());
  }

  @Test
  void rejectsPageSizesAboveTheLimit() throws Exception {
    mvc.perform(get("/api/v1/products").param("size", "101")).andExpect(status().isBadRequest());
    verify(service, never()).search(any(), any());
  }
}
