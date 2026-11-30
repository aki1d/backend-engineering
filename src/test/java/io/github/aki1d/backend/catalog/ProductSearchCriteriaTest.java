package io.github.aki1d.backend.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProductSearchCriteriaTest {

  @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
  @CsvSource({"lamp, lamp", "100%, 100\\%", "a_b, a\\_b", "back\\slash, back\\\\slash"})
  void escapesLikeWildcards(String input, String expected) {
    assertThat(ProductSearchCriteria.escapeLike(input)).isEqualTo(expected);
  }

  @ParameterizedTest(name = "stock {0} -> {1}")
  @CsvSource({"0, OUT_OF_STOCK", "-1, OUT_OF_STOCK", "1, LOW_STOCK", "5, LOW_STOCK", "6, IN_STOCK"})
  void availabilityLevels(int stock, ProductResponses.Availability expected) {
    assertThat(ProductResponses.Availability.of(stock)).isEqualTo(expected);
  }
}
