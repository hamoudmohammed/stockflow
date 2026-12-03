package com.stockflow.stock;

import java.time.Instant;

public record StockMovementResponse(
		Long id,
		Long productId,
		Long orderId,
		StockMovementType type,
		int quantityDelta,
		Instant createdAt
) {
	public static StockMovementResponse from(StockMovement movement) {
		return new StockMovementResponse(
				movement.getId(),
				movement.getProductId(),
				movement.getOrderId(),
				movement.getType(),
				movement.getQuantityDelta(),
				movement.getCreatedAt()
		);
	}
}
