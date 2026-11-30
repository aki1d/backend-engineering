package io.github.aki1d.backend.catalog;

import io.github.aki1d.backend.shared.PageResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Products API, version 2. The breaking changes against v1:
 *
 * <ul>
 *   <li>price is an object ({@code {"amount": "9.99", "currency": "EUR"}}) with the amount as a
 *       string, so JavaScript clients do not lose precision by parsing it as a float;
 *   <li>exact stock counts are replaced by an availability level, which stops leaking inventory
 *       numbers to competitors.
 * </ul>
 */
@RestController
class ProductV2Controller {

  private final ProductService service;

  ProductV2Controller(ProductService service) {
    this.service = service;
  }

  @GetMapping("/api/v2/products")
  PageResponse<ProductResponses.V2> search(@Valid ProductQuery query) {
    return PageResponse.of(
        service.search(query.criteria(), query.pageable()), ProductResponses.V2::from);
  }

  @GetMapping("/api/v2/products/{id}")
  ResponseEntity<ProductResponses.V2> get(@PathVariable long id) {
    ProductView product = service.get(id);
    return ResponseEntity.ok()
        .eTag(Long.toString(product.version()))
        .body(ProductResponses.V2.from(product));
  }
}
