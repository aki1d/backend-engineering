package io.github.aki1d.backend.auth;

import io.github.aki1d.backend.auth.AuthDtos.ChangeRoleRequest;
import io.github.aki1d.backend.auth.AuthDtos.LoginRequest;
import io.github.aki1d.backend.auth.AuthDtos.RefreshRequest;
import io.github.aki1d.backend.auth.AuthDtos.RegisterRequest;
import io.github.aki1d.backend.auth.AuthDtos.UserResponse;
import io.github.aki1d.backend.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuthController {

  private final AuthService authService;
  private final TokenService tokenService;

  AuthController(AuthService authService, TokenService tokenService) {
    this.authService = authService;
    this.tokenService = tokenService;
  }

  @PostMapping("/api/v1/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  UserResponse register(@Valid @RequestBody RegisterRequest request) {
    return UserResponse.from(authService.register(request.email(), request.password()));
  }

  @PostMapping("/api/v1/auth/login")
  TokenResponse login(@Valid @RequestBody LoginRequest request) {
    return authService.login(request.email(), request.password());
  }

  @PostMapping("/api/v1/auth/refresh")
  TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
    return tokenService.refresh(request.refreshToken());
  }

  @PostMapping("/api/v1/auth/logout")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void logout(@Valid @RequestBody RefreshRequest request) {
    tokenService.revoke(request.refreshToken());
  }

  @GetMapping("/api/v1/auth/me")
  UserResponse me(@AuthenticationPrincipal Jwt jwt) {
    return UserResponse.from(authService.get(CurrentUser.id(jwt)));
  }

  /** Path-based rule in SecurityConfig already requires ADMIN; kept here to show RBAC by path. */
  @PutMapping("/api/v1/admin/users/{userId}/role")
  UserResponse changeRole(
      @PathVariable UUID userId, @Valid @RequestBody ChangeRoleRequest request) {
    return UserResponse.from(authService.changeRole(userId, request.role()));
  }
}
