package io.github.aki1d.backend.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Request and response bodies of the auth endpoints. */
final class AuthDtos {

  private AuthDtos() {}

  /**
   * Length is the only password rule: NIST SP 800-63B recommends a minimum length and screening
   * against breached passwords over composition rules ("one digit, one symbol"). The upper bound
   * exists because bcrypt ignores input beyond 72 bytes and hashing huge inputs costs CPU.
   */
  record RegisterRequest(
      @NotBlank @Email @Size(max = 320) String email,
      @NotBlank @Size(min = 12, max = 72) String password) {}

  record LoginRequest(@NotBlank String email, @NotBlank String password) {}

  record RefreshRequest(@NotBlank String refreshToken) {}

  record ChangeRoleRequest(@NotNull UserAccount.Role role) {}

  record UserResponse(UUID id, String email, String role) {

    static UserResponse from(UserAccount user) {
      return new UserResponse(user.id(), user.email(), user.role().name());
    }
  }
}
