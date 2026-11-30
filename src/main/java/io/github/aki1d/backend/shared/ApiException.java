package io.github.aki1d.backend.shared;

import java.io.Serial;
import org.springframework.http.HttpStatus;

/**
 * An expected failure that maps to a specific HTTP status and a stable error code.
 *
 * <p>The error code ends up in the {@code type} of the RFC 9457 problem response, so clients can
 * branch on it without parsing human-readable messages.
 */
public class ApiException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  private final HttpStatus status;
  private final String code;

  public ApiException(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  public HttpStatus status() {
    return status;
  }

  public String code() {
    return code;
  }

  public static ApiException notFound(String what, Object id) {
    return new ApiException(HttpStatus.NOT_FOUND, "not-found", what + " " + id + " not found");
  }

  public static ApiException conflict(String code, String message) {
    return new ApiException(HttpStatus.CONFLICT, code, message);
  }

  public static ApiException badRequest(String code, String message) {
    return new ApiException(HttpStatus.BAD_REQUEST, code, message);
  }
}
