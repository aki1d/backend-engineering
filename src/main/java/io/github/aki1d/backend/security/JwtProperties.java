package io.github.aki1d.backend.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param secret HMAC key for HS256; at least 32 bytes (256 bits), as required by RFC 7518. It is
 *     validated at startup so a weak or missing key fails fast instead of producing weak tokens.
 */
@Validated
@ConfigurationProperties("app.jwt")
public record JwtProperties(
    @NotBlank @Size(min = 32) String secret,
    @NotBlank String issuer,
    @NotNull Duration accessTokenTtl,
    @NotNull Duration refreshTokenTtl) {}
