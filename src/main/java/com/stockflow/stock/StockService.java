package com.stockflow.stock;

import com.stockflow.product.ProductNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class StockService {

	private final StockRepository stockRepository;
	private final StockMovementRepository stockMovementRepository;

	public StockService(StockRepository stockRepository, StockMovementRepository stockMovementRepository) {
		this.stockRepository = stockRepository;
		this.stockMovementRepository = stockMovementRepository;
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
		stockMovementRepository.save(StockMovement.received(productId, quantity));
		return stock;
	}

	@Transactional(readOnly = true)
	public List<StockMovement> getMovements(Long productId) {
		if (!stockRepository.existsById(productId)) {
			throw new ProductNotFoundException(productId);
		}
		return stockMovementRepository.findByProductIdOrderByCreatedAtAscIdAsc(productId);
	}
}
