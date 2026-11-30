package io.github.aki1d.backend.shared;

import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Translates exceptions into RFC 9457 problem responses.
 *
 * <p>The parent class already handles Spring MVC's own exceptions (validation, malformed JSON,
 * unsupported media type, ...) as {@link ProblemDetail}s. This class adds application exceptions
 * and makes sure that unexpected errors never leak internals such as stack traces or SQL.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
  private static final String TYPE_PREFIX = "https://errors.backend-engineering.dev/";

  @ExceptionHandler(ApiException.class)
  ProblemDetail handleApiException(ApiException e) {
    return problem(e.status(), e.code(), e.getMessage());
  }

  @ExceptionHandler(OptimisticLockingFailureException.class)
  ProblemDetail handleOptimisticLock(OptimisticLockingFailureException e) {
    return problem(
        HttpStatus.CONFLICT,
        "concurrent-modification",
        "The resource was modified concurrently. Reload it and retry.");
  }

  @ExceptionHandler(ConstraintViolationException.class)
  ProblemDetail handleConstraintViolation(ConstraintViolationException e) {
    return problem(HttpStatus.BAD_REQUEST, "validation-failed", e.getMessage());
  }

  /**
   * {@code @PreAuthorize} failures are thrown inside the controller call, so they reach this advice
   * before Spring Security's filter could turn them into a 403. Without this handler the catch-all
   * below would report them as 500.
   */
  @ExceptionHandler(AccessDeniedException.class)
  ProblemDetail handleAccessDenied(AccessDeniedException e) {
    return problem(HttpStatus.FORBIDDEN, "forbidden", "You are not allowed to do this.");
  }

  @ExceptionHandler(Exception.class)
  ProblemDetail handleUnexpected(Exception e) {
    log.error("Unhandled exception", e);
    return problem(
        HttpStatus.INTERNAL_SERVER_ERROR, "internal-error", "An unexpected error occurred.");
  }

  static ProblemDetail problem(HttpStatus status, String code, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(URI.create(TYPE_PREFIX + code));
    problem.setProperty("code", code);
    return problem;
  }
}
