package io.github.aki1d.backend.orders;

import io.github.aki1d.backend.shared.ApiException;
import io.github.aki1d.backend.shared.AssignedIdEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

// "Order" is a reserved word in JPQL, so the entity needs a different name in queries.
@Entity(name = "PurchaseOrder")
@Table(name = "orders")
public class Order extends AssignedIdEntity<UUID> {

  @Id private UUID id;

  @Column(name = "customer_id", nullable = false)
  private UUID customerId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private OrderStatus status;

  @Column(nullable = false)
  private BigDecimal total;

  @Column(nullable = false)
  private String currency;

  @Version private long version;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
  private List<OrderLine> lines = new ArrayList<>();

  protected Order() {
    // for JPA
  }

  @Override
  public UUID getId() {
    return id;
  }

  Order(UUID id, UUID customerId, String currency, Instant createdAt) {
    this.id = id;
    this.customerId = customerId;
    this.currency = currency;
    this.status = OrderStatus.PLACED;
    this.total = BigDecimal.ZERO;
    this.createdAt = createdAt;
  }

  void addLine(long productId, int quantity, BigDecimal unitPrice, String lineCurrency) {
    if (!currency.equals(lineCurrency)) {
      throw ApiException.badRequest(
          "mixed-currencies", "All products in one order must share a currency.");
    }
    lines.add(new OrderLine(this, productId, quantity, unitPrice));
    total = total.add(unitPrice.multiply(BigDecimal.valueOf(quantity)));
  }

  void markPaid() {
    transitionTo(OrderStatus.PAID);
  }

  void cancel() {
    transitionTo(OrderStatus.CANCELLED);
  }

  private void transitionTo(OrderStatus target) {
    if (!status.canTransitionTo(target)) {
      throw ApiException.conflict(
          "invalid-order-state",
          "Order %s is %s and cannot become %s".formatted(id, status, target));
    }
    status = target;
  }

  public UUID id() {
    return id;
  }

  public UUID customerId() {
    return customerId;
  }

  public OrderStatus status() {
    return status;
  }

  public BigDecimal total() {
    return total;
  }

  public String currency() {
    return currency;
  }

  public Instant createdAt() {
    return createdAt;
  }

  public List<OrderLine> lines() {
    return Collections.unmodifiableList(lines);
  }
}
