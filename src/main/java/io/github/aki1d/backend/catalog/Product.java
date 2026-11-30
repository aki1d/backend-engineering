package io.github.aki1d.backend.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "products")
public class Product {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false)
  private String sku;

  @Column(nullable = false)
  private String name;

  @Column(nullable = false)
  private String category;

  @Column(nullable = false)
  private BigDecimal price;

  @Column(nullable = false)
  private String currency;

  @Column(nullable = false)
  private int stock;

  @Column(nullable = false)
  private boolean active;

  /**
   * Optimistic locking: Hibernate adds {@code WHERE version = ?} to every update and fails if
   * another transaction changed the row in the meantime. Also exposed to clients as the ETag.
   */
  @Version private long version;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected Product() {
    // for JPA
  }

  Product(ProductCommands.Create command, Instant now) {
    this.sku = command.sku();
    this.name = command.name();
    this.category = command.category();
    this.price = command.price();
    this.currency = command.currency();
    this.stock = command.stock();
    this.active = true;
    this.updatedAt = now;
  }

  void update(
      String newName, String newCategory, BigDecimal newPrice, boolean newActive, Instant now) {
    this.name = newName;
    this.category = newCategory;
    this.price = newPrice;
    this.active = newActive;
    this.updatedAt = now;
  }

  void restock(int quantity, Instant now) {
    this.stock += quantity;
    this.updatedAt = now;
  }

  /** Callers must hold a pessimistic lock on this row; see {@link StockReservations}. */
  void takeStock(int quantity, Instant now) {
    if (quantity > stock) {
      throw new IllegalStateException("Insufficient stock for product " + id);
    }
    this.stock -= quantity;
    this.updatedAt = now;
  }

  public Long id() {
    return id;
  }

  public String sku() {
    return sku;
  }

  public String name() {
    return name;
  }

  public String category() {
    return category;
  }

  public BigDecimal price() {
    return price;
  }

  public String currency() {
    return currency;
  }

  public int stock() {
    return stock;
  }

  public boolean active() {
    return active;
  }

  public long version() {
    return version;
  }
}
