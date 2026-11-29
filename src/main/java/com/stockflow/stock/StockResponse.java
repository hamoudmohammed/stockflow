package com.stockflow.stock;

public record StockResponse(
		Long productId,
		int quantity
) {
	public static StockResponse from(Stock stock) {
		return new StockResponse(stock.getProductId(), stock.getQuantity());
	}
}
