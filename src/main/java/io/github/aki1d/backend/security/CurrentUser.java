package io.github.aki1d.backend.security;

import java.util.Collection;
import java.util.UUID;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads the caller's identity from a validated access token. */
public final class CurrentUser {

  private CurrentUser() {}

  public static UUID id(Jwt jwt) {
    String subject = jwt.getSubject();
    if (subject == null) {
      throw new IllegalArgumentException("Access token has no subject");
    }
    return UUID.fromString(subject);
  }

  public static boolean isAdmin(Jwt jwt) {
    Collection<String> roles = jwt.getClaimAsStringList(SecurityConfig.ROLES_CLAIM);
    return roles != null && roles.contains("ADMIN");
  }

  public static String rolesClaim() {
    return SecurityConfig.ROLES_CLAIM;
  }
}
