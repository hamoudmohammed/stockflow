package com.stockflow.stock;

import com.stockflow.product.ProductNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StockService {

	private final StockRepository stockRepository;

	public StockService(StockRepository stockRepository) {
		this.stockRepository = stockRepository;
	}

	@Transactional(readOnly = true)
	public Stock getStock(Long productId) {
		return stockRepository.findById(productId)
				.orElseThrow(() -> new ProductNotFoundException(productId));
	}

	@Transactional
	public Stock receiveStock(Long productId, int quantity) {
		Stock stock = stockRepository.findByIdForUpdate(productId)
				.orElseThrow(() -> new ProductNotFoundException(productId));
		stock.receive(quantity);
		return stock;
	}
}
