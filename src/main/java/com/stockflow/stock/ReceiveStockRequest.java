package com.stockflow.stock;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReceiveStockRequest(
		@NotNull(message = "Quantity must not be null")
		@Positive(message = "Quantity must be positive")
		Integer quantity
) {
}
