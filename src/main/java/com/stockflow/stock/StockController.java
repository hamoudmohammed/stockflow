package com.stockflow.stock;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/stock")
public class StockController {

	private final StockService stockService;

	public StockController(StockService stockService) {
		this.stockService = stockService;
	}

	@GetMapping("/{id}")
	public StockResponse getStock(@PathVariable Long id) {
		return StockResponse.from(stockService.getStock(id));
	}

	@PostMapping("/{id}/receive")
	public StockResponse receiveStock(@PathVariable Long id, @Valid @RequestBody ReceiveStockRequest request) {
		return StockResponse.from(stockService.receiveStock(id, request.quantity()));
	}

	@GetMapping("/{id}/movements")
	public List<StockMovementResponse> getStockMovements(@PathVariable Long id) {
		return stockService.getMovements(id).stream()
				.map(StockMovementResponse::from)
				.toList();
	}
}
