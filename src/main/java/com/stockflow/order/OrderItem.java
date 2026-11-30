package com.stockflow.order;

import com.stockflow.product.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

@Entity
@Table(name = "order_item")
public class OrderItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	private Order order;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "product_id", nullable = false)
	private Product product;

	@Column(nullable = false)
	private int quantity;

	@Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
	private BigDecimal unitPrice;

	protected OrderItem() {
		// Required by JPA
	}

	OrderItem(Order order, Product product, int quantity, BigDecimal unitPrice) {
		this.order = Objects.requireNonNull(order, "order must not be null");
		this.product = Objects.requireNonNull(product, "product must not be null");
		if (quantity <= 0) {
			throw new IllegalArgumentException("quantity must be positive");
		}
		this.quantity = quantity;
		this.unitPrice = Objects.requireNonNull(unitPrice, "unitPrice must not be null");
		if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
			throw new IllegalArgumentException("unitPrice must not be negative");
		}
	}

	public Long getId() {
		return id;
	}

	public Order getOrder() {
		return order;
	}

	public Product getProduct() {
		return product;
	}

	public int getQuantity() {
		return quantity;
	}

	public BigDecimal getUnitPrice() {
		return unitPrice;
	}

	public BigDecimal getLineTotal() {
		return unitPrice.multiply(BigDecimal.valueOf(quantity));
	}
}
