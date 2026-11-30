package io.github.aki1d.backend.catalog;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Validated request bodies for product writes. */
final class ProductCommands {

  private ProductCommands() {}

  record Create(
      @NotBlank @Size(max = 64) @Pattern(regexp = "[A-Z0-9-]+") String sku,
      @NotBlank @Size(max = 200) String name,
      @NotBlank @Size(max = 64) String category,
      @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
      @NotBlank @Pattern(regexp = "[A-Z]{3}") String currency,
      @PositiveOrZero int stock) {}

  record Update(
      @NotBlank @Size(max = 200) String name,
      @NotBlank @Size(max = 64) String category,
      @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
      boolean active) {}

  record Restock(@Positive int quantity) {}
}
