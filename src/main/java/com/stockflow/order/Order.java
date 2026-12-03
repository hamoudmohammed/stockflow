package com.stockflow.order;

import com.stockflow.product.Product;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

@Entity
@Table(name = "orders")
public class Order {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "idempotency_key", nullable = false, unique = true, length = 128)
	private String idempotencyKey;

	@Column(name = "request_hash", nullable = false, updatable = false, length = 64)
	private String requestHash;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private OrderStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<OrderItem> items = new ArrayList<>();

	protected Order() {
		// Required by JPA
	}

	public Order(String idempotencyKey, String requestHash) {
		this.idempotencyKey = Objects.requireNonNull(idempotencyKey, "idempotencyKey must not be null");
		if (idempotencyKey.isBlank()) {
			throw new IllegalArgumentException("idempotencyKey must not be blank");
		}
		this.requestHash = Objects.requireNonNull(requestHash, "requestHash must not be null");
		if (requestHash.isBlank()) {
			throw new IllegalArgumentException("requestHash must not be blank");
		}
		this.status = OrderStatus.CREATED;
		Instant now = Instant.now();
		this.createdAt = now;
		this.updatedAt = now;
	}

	public void addItem(Product product, int quantity) {
		OrderItem item = new OrderItem(this, product, quantity, product.getPrice());
		this.items.add(item);
	}

	public void confirm() {
		if (this.status != OrderStatus.CREATED) {
			throw new InvalidOrderStateTransitionException(this.id, this.status, OrderStatus.CONFIRMED);
		}
		this.status = OrderStatus.CONFIRMED;
		this.updatedAt = Instant.now();
	}

	public void cancel() {
		if (this.status != OrderStatus.CREATED && this.status != OrderStatus.CONFIRMED) {
			throw new InvalidOrderStateTransitionException(this.id, this.status, OrderStatus.CANCELLED);
		}
		this.status = OrderStatus.CANCELLED;
		this.updatedAt = Instant.now();
	}

	public Long getId() {
		return id;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public String getRequestHash() {
		return requestHash;
	}

	public OrderStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public List<OrderItem> getItems() {
		return Collections.unmodifiableList(items);
	}

	public BigDecimal getTotalAmount() {
		return items.stream()
				.map(OrderItem::getLineTotal)
				.reduce(BigDecimal.ZERO, BigDecimal::add);
	}
}
