package io.github.aki1d.backend.auth;

import io.github.aki1d.backend.shared.ApiException;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AuthService {

  private final UserAccountRepository users;
  private final PasswordEncoder passwordEncoder;
  private final TokenService tokens;
  private final Clock clock;
  // Compared against when the email is unknown, so that "unknown email" and "wrong password"
  // take the same time and the response time does not reveal which accounts exist.
  private final String dummyHash;

  AuthService(
      UserAccountRepository users,
      PasswordEncoder passwordEncoder,
      TokenService tokens,
      Clock clock) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.tokens = tokens;
    this.clock = clock;
    this.dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  @Transactional
  public UserAccount register(String email, String password) {
    String normalised = UserAccount.normaliseEmail(email);
    if (users.existsByEmail(normalised)) {
      throw ApiException.conflict("email-taken", "An account with this email already exists.");
    }
    try {
      return users.saveAndFlush(
          new UserAccount(
              normalised,
              passwordEncoder.encode(password),
              UserAccount.Role.USER,
              clock.instant()));
    } catch (DataIntegrityViolationException e) {
      // Two concurrent registrations passed the exists check; the unique index decided.
      throw ApiException.conflict("email-taken", "An account with this email already exists.");
    }
  }

  @Transactional
  public TokenResponse login(String email, String password) {
    Optional<UserAccount> user = users.findByEmail(UserAccount.normaliseEmail(email));
    String hash = user.map(UserAccount::passwordHash).orElse(dummyHash);
    boolean matches = passwordEncoder.matches(password, hash);
    if (user.isEmpty() || !matches) {
      // Same message for both cases: do not reveal whether the email is registered.
      throw new ApiException(
          HttpStatus.UNAUTHORIZED, "invalid-credentials", "Email or password is incorrect.");
    }
    return tokens.issueFor(user.get());
  }

  @Transactional
  public UserAccount changeRole(UUID userId, UserAccount.Role role) {
    UserAccount user =
        users.findById(userId).orElseThrow(() -> ApiException.notFound("User", userId));
    user.changeRole(role);
    return user;
  }

  @Transactional(readOnly = true)
  public UserAccount get(UUID userId) {
    return users.findById(userId).orElseThrow(() -> ApiException.notFound("User", userId));
  }
}
