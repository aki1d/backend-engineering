package io.github.aki1d.backend.auth;

/** Token response in the shape defined by RFC 6749, section 5.1 (camel-cased for JSON style). */
public record TokenResponse(
    String accessToken, String tokenType, long expiresIn, String refreshToken) {}
