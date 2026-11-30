package io.github.aki1d.backend.catalog;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

interface ProductRepository
    extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {

  boolean existsBySku(String sku);

  /**
   * {@code SELECT ... FOR UPDATE}, always in ascending id order. Two orders that share products
   * then lock them in the same sequence, which rules out lock-ordering deadlocks.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from Product p where p.id in :ids order by p.id")
  List<Product> findAllByIdForUpdate(Collection<Long> ids);
}
