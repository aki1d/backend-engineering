package io.github.aki1d.backend.catalog;

import java.math.BigDecimal;

/** Public representations of a product, one per API version. */
final class ProductResponses {

  static final int LOW_STOCK_THRESHOLD = 5;

  private ProductResponses() {}

  record V1(
      long id,
      String sku,
      String name,
      String category,
      BigDecimal price,
      String currency,
      int stock) {

    static V1 from(ProductView p) {
      return new V1(p.id(), p.sku(), p.name(), p.category(), p.price(), p.currency(), p.stock());
    }
  }

  record V2(
      long id, String sku, String name, String category, Price price, Availability availability) {

    static V2 from(ProductView p) {
      return new V2(
          p.id(),
          p.sku(),
          p.name(),
          p.category(),
          new Price(p.price().toPlainString(), p.currency()),
          Availability.of(p.stock()));
    }
  }

  record Price(String amount, String currency) {}

  enum Availability {
    IN_STOCK,
    LOW_STOCK,
    OUT_OF_STOCK;

    static Availability of(int stock) {
      if (stock <= 0) {
        return OUT_OF_STOCK;
      }
      return stock <= LOW_STOCK_THRESHOLD ? LOW_STOCK : IN_STOCK;
    }
  }
}
