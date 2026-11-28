package com.stockflow.product;

import com.stockflow.stock.Stock;
import com.stockflow.stock.StockRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class ProductService {

	private final ProductRepository productRepository;
	private final StockRepository stockRepository;

	public ProductService(ProductRepository productRepository, StockRepository stockRepository) {
		this.productRepository = productRepository;
		this.stockRepository = stockRepository;
	}

	@Transactional
	public Product createProduct(String sku, String name, BigDecimal price) {
		if (productRepository.existsBySku(sku)) {
			throw new DuplicateSkuException(sku);
		}
		Product savedProduct = productRepository.save(new Product(sku, name, price));
		stockRepository.save(new Stock(savedProduct));
		return savedProduct;
	}

	@Transactional(readOnly = true)
	public Product getProduct(Long id) {
		return productRepository.findById(id)
				.orElseThrow(() -> new ProductNotFoundException(id));
	}

	@Transactional(readOnly = true)
	public List<Product> getAllProducts() {
		return productRepository.findAll();
	}
}
