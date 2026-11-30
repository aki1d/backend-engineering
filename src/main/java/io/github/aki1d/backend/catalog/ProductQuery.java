package io.github.aki1d.backend.catalog;

import io.github.aki1d.backend.shared.ApiException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Query parameters of the product listing, bound from the URL by Spring MVC ({@code
 * ?category=...&minPrice=...&page=1&sort=price,desc}) and validated as one object. Absent values
 * fall back to defaults.
 */
record ProductQuery(
    String category,
    String q,
    BigDecimal minPrice,
    BigDecimal maxPrice,
    Boolean inStock,
    @Min(0) Integer page,
    @Min(1) @Max(ProductQuery.MAX_PAGE_SIZE) Integer size,
    String sort) {

  static final int MAX_PAGE_SIZE = 100;
  private static final int DEFAULT_PAGE_SIZE = 20;
  private static final String DEFAULT_SORT = "name";
  private static final Set<String> SORTABLE = Set.of("name", "price", "updatedAt");

  ProductSearchCriteria criteria() {
    return new ProductSearchCriteria(category, q, minPrice, maxPrice, inStock);
  }

  Pageable pageable() {
    String[] parts = (sort == null || sort.isBlank() ? DEFAULT_SORT : sort).split(",", 2);
    String property = parts[0].trim();
    if (!SORTABLE.contains(property)) {
      // Whitelisting stops clients from sorting by unindexed or internal columns.
      throw ApiException.badRequest(
          "invalid-sort", "Sorting is supported by " + SORTABLE + ", not '" + property + "'.");
    }
    Sort.Direction direction =
        parts.length > 1 && parts[1].trim().equalsIgnoreCase("desc")
            ? Sort.Direction.DESC
            : Sort.Direction.ASC;
    // Secondary sort by id keeps page boundaries stable when many rows share the sort value.
    return PageRequest.of(
        page == null ? 0 : page,
        size == null ? DEFAULT_PAGE_SIZE : size,
        Sort.by(direction, property).and(Sort.by("id")));
  }
}
