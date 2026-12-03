package com.stockflow.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "stock_movement")
public class StockMovement {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "product_id", nullable = false, updatable = false)
	private Long productId;

	@Column(name = "order_id", updatable = false)
	private Long orderId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 32)
	private StockMovementType type;

	@Column(name = "quantity_delta", nullable = false, updatable = false)
	private int quantityDelta;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected StockMovement() {
		// Required by JPA
	}

	private StockMovement(Long productId, Long orderId, StockMovementType type, int quantityDelta) {
		this.productId = Objects.requireNonNull(productId, "productId must not be null");
		this.orderId = orderId;
		this.type = Objects.requireNonNull(type, "type must not be null");
		this.quantityDelta = quantityDelta;
		this.createdAt = Instant.now();
	}

	public static StockMovement received(Long productId, int quantity) {
		requirePositive(quantity);
		return new StockMovement(productId, null, StockMovementType.RECEIVED, quantity);
	}

	public static StockMovement reserved(Long productId, Long orderId, int quantity) {
		requirePositive(quantity);
		Objects.requireNonNull(orderId, "orderId must not be null");
		return new StockMovement(productId, orderId, StockMovementType.RESERVED, -quantity);
	}

	public static StockMovement released(Long productId, Long orderId, int quantity) {
		requirePositive(quantity);
		Objects.requireNonNull(orderId, "orderId must not be null");
		return new StockMovement(productId, orderId, StockMovementType.RELEASED, quantity);
	}

	private static void requirePositive(int quantity) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("Movement quantity must be positive");
		}
	}

	public Long getId() {
		return id;
	}

	public Long getProductId() {
		return productId;
	}

	public Long getOrderId() {
		return orderId;
	}

	public StockMovementType getType() {
		return type;
	}

	public int getQuantityDelta() {
		return quantityDelta;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}
}
