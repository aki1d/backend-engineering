package io.github.aki1d.backend.catalog;

import io.github.aki1d.backend.shared.ApiException;
import java.time.Clock;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class ProductService {

  private final ProductRepository products;
  private final Clock clock;

  ProductService(ProductRepository products, Clock clock) {
    this.products = products;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public Page<ProductView> search(ProductSearchCriteria criteria, Pageable pageable) {
    return products.findAll(criteria.toSpecification(), pageable).map(ProductView::from);
  }

  @Cacheable(cacheNames = CacheConfig.PRODUCTS, key = "#id")
  @Transactional(readOnly = true)
  public ProductView get(long id) {
    return products
        .findById(id)
        .filter(Product::active)
        .map(ProductView::from)
        .orElseThrow(() -> ApiException.notFound("Product", id));
  }

  @Transactional
  public ProductView create(ProductCommands.Create command) {
    if (products.existsBySku(command.sku())) {
      throw ApiException.conflict("sku-taken", "A product with SKU " + command.sku() + " exists.");
    }
    return ProductView.from(products.saveAndFlush(new Product(command, clock.instant())));
  }

  /**
   * Conditional update: the caller must prove it has seen the current version (HTTP If-Match). This
   * prevents lost updates when two admins edit the same product: the second write fails with 412
   * instead of silently overwriting the first.
   */
  @CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
  @Transactional
  public ProductView update(long id, long expectedVersion, ProductCommands.Update command) {
    Product product = products.findById(id).orElseThrow(() -> ApiException.notFound("Product", id));
    if (product.version() != expectedVersion) {
      throw new ApiException(
          HttpStatus.PRECONDITION_FAILED,
          "version-mismatch",
          "Product was modified since version " + expectedVersion + ".");
    }
    product.update(
        command.name(), command.category(), command.price(), command.active(), clock.instant());
    // Flush now so the version check of a concurrent writer fails inside this request.
    return ProductView.from(products.saveAndFlush(product));
  }

  @CacheEvict(cacheNames = CacheConfig.PRODUCTS, key = "#id")
  @Transactional
  public ProductView restock(long id, int quantity) {
    Product product = products.findById(id).orElseThrow(() -> ApiException.notFound("Product", id));
    product.restock(quantity, clock.instant());
    return ProductView.from(products.saveAndFlush(product));
  }
}
