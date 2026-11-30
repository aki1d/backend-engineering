package io.github.aki1d.backend.orders;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, IdempotencyRecord.Key> {

  @Modifying
  @Query("delete from IdempotencyRecord r where r.createdAt < :cutoff")
  int deleteCreatedBefore(Instant cutoff);
}
