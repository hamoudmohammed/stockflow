package com.stockflow.stock;

import com.stockflow.product.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.Objects;

@Entity
@Table(name = "stock")
public class Stock {

	@Id
	@Column(name = "product_id")
	private Long productId;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@MapsId
	@JoinColumn(name = "product_id")
	private Product product;

	@Column(nullable = false)
	private int quantity;

	@Version
	@Column(nullable = false)
	private Long version;

	protected Stock() {
		// Required by JPA
	}

	public Stock(Product product) {
		this.product = Objects.requireNonNull(product, "product must not be null");
		this.quantity = 0;
	}

	public void receive(int amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("Receive amount must be positive");
		}
		this.quantity += amount;
	}

	public void reserve(int amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("Reserve amount must be positive");
		}
		if (this.quantity < amount) {
			throw new IllegalStateException("Insufficient stock for product " + productId);
		}
		this.quantity -= amount;
	}

	public void release(int amount) {
		if (amount <= 0) {
			throw new IllegalArgumentException("Release amount must be positive");
		}
		this.quantity += amount;
	}

	public Long getProductId() {
		return productId;
	}

	public Product getProduct() {
		return product;
	}

	public int getQuantity() {
		return quantity;
	}

	public Long getVersion() {
		return version;
	}
}
