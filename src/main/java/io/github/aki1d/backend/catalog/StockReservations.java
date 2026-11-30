package io.github.aki1d.backend.catalog;

import io.github.aki1d.backend.shared.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The catalog's public API for other modules: take and return stock.
 *
 * <p>It must run inside the caller's transaction ({@code MANDATORY}), so that stock changes and the
 * order that caused them commit or roll back together.
 *
 * <p><b>Why pessimistic locking here</b>, when product edits use optimistic locking: stock is a hot
 * spot. During a sale many orders hit the same product at once; with optimistic locking most of
 * them would fail on the version check and have to retry. {@code SELECT ... FOR UPDATE} queues them
 * instead, and each sees the stock left by the previous one.
 */
@Service
public class StockReservations {

  private final ProductRepository products;
  private final CacheManager cacheManager;
  private final Clock clock;

  StockReservations(ProductRepository products, CacheManager cacheManager, Clock clock) {
    this.products = products;
    this.cacheManager = cacheManager;
    this.clock = clock;
  }

  public record Request(long productId, int quantity) {}

  public record Reserved(long productId, int quantity, BigDecimal unitPrice, String currency) {}

  @Transactional(propagation = Propagation.MANDATORY)
  public List<Reserved> reserve(List<Request> requests) {
    Map<Long, Product> locked =
        products.findAllByIdForUpdate(requests.stream().map(Request::productId).toList()).stream()
            .collect(Collectors.toMap(Product::id, Function.identity()));

    List<Reserved> reserved =
        requests.stream()
            .map(
                request -> {
                  Product product = locked.get(request.productId());
                  if (product == null || !product.active()) {
                    throw ApiException.notFound("Product", request.productId());
                  }
                  if (product.stock() < request.quantity()) {
                    throw ApiException.conflict(
                        "insufficient-stock",
                        "Only %d left of product %d"
                            .formatted(product.stock(), request.productId()));
                  }
                  product.takeStock(request.quantity(), clock.instant());
                  return new Reserved(
                      product.id(), request.quantity(), product.price(), product.currency());
                })
            .toList();
    evict(locked.keySet());
    return reserved;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void release(List<Request> requests) {
    for (Product product :
        products.findAllByIdForUpdate(requests.stream().map(Request::productId).toList())) {
      requests.stream()
          .filter(request -> request.productId() == product.id())
          .forEach(request -> product.restock(request.quantity(), clock.instant()));
    }
    evict(requests.stream().map(Request::productId).toList());
  }

  /** The cache manager is transaction-aware, so this eviction happens after commit. */
  private void evict(Iterable<Long> productIds) {
    Cache cache = cacheManager.getCache(CacheConfig.PRODUCTS);
    if (cache != null) {
      productIds.forEach(cache::evict);
    }
  }
}
