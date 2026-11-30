package com.stockflow.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record OrderResponse(
		Long id,
		String idempotencyKey,
		OrderStatus status,
		BigDecimal totalAmount,
		Instant createdAt,
		Instant updatedAt,
		List<OrderItemResponse> items
) {
	public record OrderItemResponse(
			Long productId,
			String sku,
			String productName,
			int quantity,
			BigDecimal unitPrice,
			BigDecimal lineTotal
	) {
		public static OrderItemResponse from(OrderItem item) {
			return new OrderItemResponse(
					item.getProduct().getId(),
					item.getProduct().getSku(),
					item.getProduct().getName(),
					item.getQuantity(),
					item.getUnitPrice(),
					item.getLineTotal()
			);
		}
	}

	public static OrderResponse from(Order order) {
		List<OrderItemResponse> itemResponses = order.getItems().stream()
				.map(OrderItemResponse::from)
				.toList();
		return new OrderResponse(
				order.getId(),
				order.getIdempotencyKey(),
				order.getStatus(),
				order.getTotalAmount(),
				order.getCreatedAt(),
				order.getUpdatedAt(),
				itemResponses
		);
	}
}
