package io.github.aki1d.backend.orders;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

interface OrderRepository extends JpaRepository<Order, UUID> {

  /** Loads the lines in the same query: avoids N+1 selects when rendering an order. */
  @EntityGraph(attributePaths = "lines")
  Optional<Order> findWithLinesById(UUID id);

  Page<Order> findByCustomerId(UUID customerId, Pageable pageable);
}
