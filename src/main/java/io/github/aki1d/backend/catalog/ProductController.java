package io.github.aki1d.backend.catalog;

import io.github.aki1d.backend.shared.ApiException;
import io.github.aki1d.backend.shared.PageResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Products API, version 1. Version 2 lives in {@link ProductV2Controller}; both share the service
 * layer and differ only in their representation.
 *
 * <p>Version 1 is deprecated: responses carry {@code Deprecation} (RFC 9745), {@code Sunset} (RFC
 * 8594) and a {@code Link} to the successor, so clients learn about the change from the API itself.
 */
@RestController
class ProductController {

  private static final String DEPRECATION = "@1798761600"; // 2027-01-01T00:00:00Z
  private static final String SUNSET = "Thu, 01 Jul 2027 00:00:00 GMT";

  private final ProductService service;

  ProductController(ProductService service) {
    this.service = service;
  }

  @GetMapping("/api/v1/products")
  ResponseEntity<PageResponse<ProductResponses.V1>> search(@Valid ProductQuery query) {
    var result = service.search(query.criteria(), query.pageable());
    return deprecated(ResponseEntity.ok()).body(PageResponse.of(result, ProductResponses.V1::from));
  }

  @GetMapping("/api/v1/products/{id}")
  ResponseEntity<ProductResponses.V1> get(@PathVariable long id) {
    ProductView product = service.get(id);
    return deprecated(ResponseEntity.ok())
        .eTag(Long.toString(product.version()))
        .body(ProductResponses.V1.from(product));
  }

  @PostMapping("/api/v1/products")
  @PreAuthorize("hasRole('ADMIN')")
  ResponseEntity<ProductResponses.V1> create(@Valid @RequestBody ProductCommands.Create command) {
    ProductView created = service.create(command);
    return ResponseEntity.created(URI.create("/api/v1/products/" + created.id()))
        .eTag(Long.toString(created.version()))
        .body(ProductResponses.V1.from(created));
  }

  @PutMapping("/api/v1/products/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  ResponseEntity<ProductResponses.V1> update(
      @PathVariable long id,
      @RequestHeader(name = HttpHeaders.IF_MATCH, required = false) String ifMatch,
      @Valid @RequestBody ProductCommands.Update command) {
    ProductView updated = service.update(id, parseVersion(ifMatch), command);
    return ResponseEntity.ok()
        .eTag(Long.toString(updated.version()))
        .body(ProductResponses.V1.from(updated));
  }

  @PostMapping("/api/v1/products/{id}/restock")
  @PreAuthorize("hasRole('ADMIN')")
  ProductResponses.V1 restock(
      @PathVariable long id, @Valid @RequestBody ProductCommands.Restock command) {
    return ProductResponses.V1.from(service.restock(id, command.quantity()));
  }

  /** Accepts a strong ETag ({@code "3"}) or a bare version ({@code 3}). */
  static long parseVersion(String ifMatch) {
    if (ifMatch == null || ifMatch.isBlank()) {
      throw new ApiException(
          HttpStatus.PRECONDITION_REQUIRED,
          "if-match-required",
          "Send the product's ETag in If-Match to update it.");
    }
    try {
      return Long.parseLong(ifMatch.trim().replace("\"", ""));
    } catch (NumberFormatException e) {
      throw ApiException.badRequest("invalid-if-match", "If-Match must be a product ETag.");
    }
  }

  private static ResponseEntity.BodyBuilder deprecated(ResponseEntity.BodyBuilder builder) {
    return builder
        .header("Deprecation", DEPRECATION)
        .header("Sunset", SUNSET)
        .header(HttpHeaders.LINK, "</api/v2/products>; rel=\"successor-version\"");
  }
}
