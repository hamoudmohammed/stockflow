package com.stockflow.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateOrderRequest(
		@NotBlank(message = "idempotencyKey must not be blank")
		@Size(max = 128, message = "idempotencyKey must not exceed 128 characters")
		String idempotencyKey,

		@NotEmpty(message = "items must not be empty")
		List<@Valid OrderItemRequest> items
) {
	public record OrderItemRequest(
			@NotNull(message = "productId must not be null")
			Long productId,

			@NotNull(message = "quantity must not be null")
			@Positive(message = "quantity must be positive")
			Integer quantity
	) {
	}
}
