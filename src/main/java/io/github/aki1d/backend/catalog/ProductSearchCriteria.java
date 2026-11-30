package io.github.aki1d.backend.catalog;

import java.math.BigDecimal;
import java.util.Locale;
import org.springframework.data.jpa.domain.Specification;

/**
 * Optional filters, each translated into a JPA {@link Specification}. Only filters that are present
 * become SQL predicates, and all values are bound as parameters, never concatenated.
 */
record ProductSearchCriteria(
    String category, String query, BigDecimal minPrice, BigDecimal maxPrice, Boolean inStock) {

  Specification<Product> toSpecification() {
    Specification<Product> spec = (root, q, cb) -> cb.isTrue(root.get("active"));
    if (category != null && !category.isBlank()) {
      spec = spec.and((root, q, cb) -> cb.equal(root.get("category"), category));
    }
    if (query != null && !query.isBlank()) {
      String pattern = "%" + escapeLike(query.toLowerCase(Locale.ROOT)) + "%";
      spec = spec.and((root, q, cb) -> cb.like(cb.lower(root.get("name")), pattern, '\\'));
    }
    if (minPrice != null) {
      spec = spec.and((root, q, cb) -> cb.greaterThanOrEqualTo(root.get("price"), minPrice));
    }
    if (maxPrice != null) {
      spec = spec.and((root, q, cb) -> cb.lessThanOrEqualTo(root.get("price"), maxPrice));
    }
    if (Boolean.TRUE.equals(inStock)) {
      spec = spec.and((root, q, cb) -> cb.greaterThan(root.get("stock"), 0));
    }
    return spec;
  }

  /** User input must not be able to inject LIKE wildcards ("%" would match everything). */
  static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
