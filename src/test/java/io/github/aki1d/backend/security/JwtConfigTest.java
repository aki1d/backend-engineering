package io.github.aki1d.backend.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class JwtConfigTest {

  private static final String SECRET = "unit-test-secret-with-at-least-thirty-two-bytes";
  private static final JwtProperties PROPERTIES =
      new JwtProperties(SECRET, "backend-engineering", Duration.ofMinutes(15), Duration.ofDays(1));

  private final JwtConfig config = new JwtConfig();

  @Test
  void decoderAcceptsTokensFromTheEncoder() {
    String token = encode(PROPERTIES, "backend-engineering", Instant.now().plusSeconds(60));

    Jwt jwt = config.jwtDecoder(PROPERTIES).decode(token);

    assertThat(jwt.getSubject()).isEqualTo("user-1");
    assertThat(CurrentUser.isAdmin(jwt)).isTrue();
  }

  @Test
  void rejectsTokensFromAnotherIssuer() {
    String token = encode(PROPERTIES, "someone-else", Instant.now().plusSeconds(60));

    assertThatThrownBy(() -> config.jwtDecoder(PROPERTIES).decode(token))
        .isInstanceOf(JwtValidationException.class);
  }

  @Test
  void rejectsExpiredTokens() {
    // Default validators allow 60 seconds of clock skew.
    String token = encode(PROPERTIES, "backend-engineering", Instant.now().minusSeconds(120));

    assertThatThrownBy(() -> config.jwtDecoder(PROPERTIES).decode(token))
        .isInstanceOf(JwtValidationException.class);
  }

  @Test
  void rejectsTokensSignedWithAnotherKey() {
    var other =
        new JwtProperties(
            "a-completely-different-secret-of-sufficient-length",
            "backend-engineering",
            Duration.ofMinutes(15),
            Duration.ofDays(1));
    String forged = encode(other, "backend-engineering", Instant.now().plusSeconds(60));

    assertThatThrownBy(() -> config.jwtDecoder(PROPERTIES).decode(forged))
        .hasMessageContaining("Signed JWT rejected");
  }

  @Test
  void shortSecretsFailValidation() {
    Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
    var weak = new JwtProperties("too-short", "issuer", Duration.ofMinutes(1), Duration.ofDays(1));

    assertThat(validator.validate(weak))
        .extracting(v -> v.getPropertyPath().toString())
        .contains("secret");
  }

  private String encode(JwtProperties properties, String issuer, Instant expiresAt) {
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject("user-1")
            .issuedAt(expiresAt.minusSeconds(900))
            .expiresAt(expiresAt)
            .claim(CurrentUser.rolesClaim(), List.of("ADMIN"))
            .build();
    return config
        .jwtEncoder(properties)
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }
}
