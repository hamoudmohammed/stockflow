package com.stockflow.product;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CreateProductRequest(
		@NotBlank(message = "SKU must not be blank")
		@Size(max = 64, message = "SKU must not exceed 64 characters")
		String sku,

		@NotBlank(message = "Name must not be blank")
		@Size(max = 255, message = "Name must not exceed 255 characters")
		String name,

		@NotNull(message = "Price must not be null")
		@DecimalMin(value = "0.00", message = "Price must not be negative")
		BigDecimal price
) {
}
