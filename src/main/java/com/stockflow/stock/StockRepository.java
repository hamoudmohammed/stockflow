package com.stockflow.stock;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StockRepository extends JpaRepository<Stock, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT s FROM Stock s WHERE s.productId = :productId")
	Optional<Stock> findByIdForUpdate(@Param("productId") Long productId);

	@Modifying(clearAutomatically = true, flushAutomatically = true)
	@Query("""
			UPDATE Stock s
			SET s.quantity = s.quantity - :quantity, s.version = s.version + 1
			WHERE s.productId = :productId AND s.quantity >= :quantity
			""")
	int reserveStockAtomically(@Param("productId") Long productId, @Param("quantity") int quantity);
}
