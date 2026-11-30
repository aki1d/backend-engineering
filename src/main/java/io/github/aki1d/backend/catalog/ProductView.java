package io.github.aki1d.backend.catalog;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;

/**
 * Immutable snapshot of a product. This, not the JPA entity, is what gets cached: entities are
 * mutable, attached to a persistence context and may hold lazy proxies, none of which belongs in
 * Redis.
 */
public record ProductView(
    long id,
    String sku,
    String name,
    String category,
    BigDecimal price,
    String currency,
    int stock,
    long version)
    implements Serializable {

  @Serial private static final long serialVersionUID = 1L;

  static ProductView from(Product product) {
    return new ProductView(
        product.id(),
        product.sku(),
        product.name(),
        product.category(),
        product.price(),
        product.currency(),
        product.stock(),
        product.version());
  }
}
