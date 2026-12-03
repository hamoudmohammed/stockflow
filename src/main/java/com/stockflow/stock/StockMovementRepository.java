package com.stockflow.stock;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

	List<StockMovement> findByProductIdOrderByCreatedAtAscIdAsc(Long productId);

	List<StockMovement> findByOrderIdOrderByIdAsc(Long orderId);
}
