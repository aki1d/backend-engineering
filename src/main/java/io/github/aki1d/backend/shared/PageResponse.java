package io.github.aki1d.backend.shared;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/**
 * Stable JSON shape for paginated responses. Serialising Spring's {@link Page} directly would tie
 * the public API to framework internals that change between versions.
 */
public record PageResponse<T>(
    List<T> items, int page, int size, long totalItems, int totalPages, boolean hasNext) {

  public static <E, T> PageResponse<T> of(Page<E> page, Function<? super E, T> mapper) {
    return new PageResponse<>(
        page.getContent().stream().<T>map(mapper).toList(),
        page.getNumber(),
        page.getSize(),
        page.getTotalElements(),
        page.getTotalPages(),
        page.hasNext());
  }
}
