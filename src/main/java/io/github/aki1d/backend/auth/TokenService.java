package io.github.aki1d.backend.auth;

import io.github.aki1d.backend.security.CurrentUser;
import io.github.aki1d.backend.security.JwtProperties;
import io.github.aki1d.backend.shared.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues short-lived JWT access tokens and long-lived, rotating, opaque refresh tokens.
 *
 * <p>Access tokens are self-contained and validated without a database lookup, so they cannot be
 * revoked before they expire; hence the short TTL. Refresh tokens are random strings checked
 * against the database, so they can be revoked (logout, reuse detection).
 */
@Service
public class TokenService {

  private static final int REFRESH_TOKEN_BYTES = 32;

  private final JwtEncoder jwtEncoder;
  private final JwtProperties properties;
  private final RefreshTokenRepository refreshTokens;
  private final UserAccountRepository users;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  TokenService(
      JwtEncoder jwtEncoder,
      JwtProperties properties,
      RefreshTokenRepository refreshTokens,
      UserAccountRepository users,
      Clock clock) {
    this.jwtEncoder = jwtEncoder;
    this.properties = properties;
    this.refreshTokens = refreshTokens;
    this.users = users;
    this.clock = clock;
  }

  @Transactional
  public TokenResponse issueFor(UserAccount user) {
    return issue(user, UUID.randomUUID());
  }

  /**
   * Exchanges a refresh token for a new token pair. The presented token is consumed; presenting it
   * again revokes every token in its family.
   */
  @Transactional(noRollbackFor = ApiException.class)
  public TokenResponse refresh(String presentedToken) {
    Instant now = clock.instant();
    RefreshToken token =
        refreshTokens
            .findByTokenHashForUpdate(sha256(presentedToken))
            .orElseThrow(TokenService::invalidRefreshToken);
    if (token.wasAlreadyUsed()) {
      // Either an attacker or the legitimate client is replaying a rotated token; we cannot tell
      // which, so both lose the session. The commit must happen despite the exception.
      refreshTokens.revokeFamily(token.familyId(), now);
      throw invalidRefreshToken();
    }
    if (!token.isUsable(now)) {
      throw invalidRefreshToken();
    }
    token.markUsed(now);
    UserAccount user =
        users.findById(token.userId()).orElseThrow(TokenService::invalidRefreshToken);
    return issue(user, token.familyId());
  }

  @Transactional
  public void revoke(String presentedToken) {
    refreshTokens
        .findByTokenHashForUpdate(sha256(presentedToken))
        .ifPresent(token -> refreshTokens.revokeFamily(token.familyId(), clock.instant()));
  }

  private TokenResponse issue(UserAccount user, UUID familyId) {
    Instant now = clock.instant();
    Instant accessExpiry = now.plus(properties.accessTokenTtl());
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(properties.issuer())
            .subject(user.id().toString())
            .issuedAt(now)
            .expiresAt(accessExpiry)
            .id(UUID.randomUUID().toString())
            .claim(CurrentUser.rolesClaim(), List.of(user.role().name()))
            .build();
    String accessToken =
        jwtEncoder
            .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
            .getTokenValue();

    String refreshToken = randomToken();
    refreshTokens.save(
        new RefreshToken(
            user.id(), sha256(refreshToken), familyId, now.plus(properties.refreshTokenTtl())));
    return new TokenResponse(
        accessToken, "Bearer", properties.accessTokenTtl().toSeconds(), refreshToken);
  }

  private String randomToken() {
    byte[] bytes = new byte[REFRESH_TOKEN_BYTES];
    random.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  static String sha256(String value) {
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is required by every Java platform", e);
    }
  }

  private static ApiException invalidRefreshToken() {
    return new ApiException(
        HttpStatus.UNAUTHORIZED, "invalid-refresh-token", "Refresh token is invalid or expired.");
  }
}
