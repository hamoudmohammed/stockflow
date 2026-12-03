package com.stockflow.order;

import com.stockflow.product.Product;
import com.stockflow.product.ProductNotFoundException;
import com.stockflow.product.ProductRepository;
import com.stockflow.stock.Stock;
import com.stockflow.stock.StockMovement;
import com.stockflow.stock.StockMovementRepository;
import com.stockflow.stock.StockRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class OrderService {

	private final OrderRepository orderRepository;
	private final ProductRepository productRepository;
	private final StockRepository stockRepository;
	private final StockMovementRepository stockMovementRepository;
	private final TransactionTemplate transactionTemplate;

	public OrderService(
			OrderRepository orderRepository,
			ProductRepository productRepository,
			StockRepository stockRepository,
			StockMovementRepository stockMovementRepository,
			TransactionTemplate transactionTemplate
	) {
		this.orderRepository = orderRepository;
		this.productRepository = productRepository;
		this.stockRepository = stockRepository;
		this.stockMovementRepository = stockMovementRepository;
		this.transactionTemplate = transactionTemplate;
	}

	public record OrderItemCommand(Long productId, int quantity) {
	}

	public Order createOrder(String idempotencyKey, List<OrderItemCommand> itemCommands) {
		List<OrderItemCommand> sortedCommands = validateAndSort(idempotencyKey, itemCommands);
		String requestHash = computeRequestHash(sortedCommands);

		try {
			return transactionTemplate.execute(
					status -> createOrderWithPessimisticLock(idempotencyKey, requestHash, sortedCommands)
			);
		} catch (DataIntegrityViolationException ex) {
			return orderRepository.findByIdempotencyKeyWithItems(idempotencyKey)
					.map(existing -> verifyMatchingPayload(existing, requestHash))
					.orElseThrow(() -> ex);
		}
	}

	public Order createOrderWithOptimisticLocking(
			String idempotencyKey,
			List<OrderItemCommand> itemCommands,
			int maxRetries
	) {
		if (maxRetries < 1) {
			throw new IllegalArgumentException("maxRetries must be at least 1");
		}
		List<OrderItemCommand> sortedCommands = validateAndSort(idempotencyKey, itemCommands);
		String requestHash = computeRequestHash(sortedCommands);

		ObjectOptimisticLockingFailureException lastFailure = null;
		for (int attempt = 1; attempt <= maxRetries; attempt++) {
			try {
				return transactionTemplate.execute(
						status -> createOrderOptimistically(idempotencyKey, requestHash, sortedCommands)
				);
			} catch (ObjectOptimisticLockingFailureException ex) {
				lastFailure = ex;
			} catch (DataIntegrityViolationException ex) {
				return orderRepository.findByIdempotencyKeyWithItems(idempotencyKey)
						.map(existing -> verifyMatchingPayload(existing, requestHash))
						.orElseThrow(() -> ex);
			}
		}
		throw lastFailure;
	}

	public Order createOrderWithAtomicUpdate(String idempotencyKey, List<OrderItemCommand> itemCommands) {
		List<OrderItemCommand> sortedCommands = validateAndSort(idempotencyKey, itemCommands);
		String requestHash = computeRequestHash(sortedCommands);

		try {
			return transactionTemplate.execute(
					status -> createOrderAtomically(idempotencyKey, requestHash, sortedCommands)
			);
		} catch (DataIntegrityViolationException ex) {
			return orderRepository.findByIdempotencyKeyWithItems(idempotencyKey)
					.map(existing -> verifyMatchingPayload(existing, requestHash))
					.orElseThrow(() -> ex);
		}
	}

	private List<OrderItemCommand> validateAndSort(String idempotencyKey, List<OrderItemCommand> itemCommands) {
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			throw new IllegalArgumentException("idempotencyKey must not be blank");
		}
		if (itemCommands == null || itemCommands.isEmpty()) {
			throw new IllegalArgumentException("Order must contain at least one item");
		}

		Set<Long> seenProductIds = new HashSet<>();
		for (OrderItemCommand command : itemCommands) {
			if (command.productId() == null) {
				throw new IllegalArgumentException("productId must not be null");
			}
			if (command.quantity() <= 0) {
				throw new IllegalArgumentException("quantity must be positive");
			}
			if (!seenProductIds.add(command.productId())) {
				throw new IllegalArgumentException("Duplicate productId in order: " + command.productId());
			}
		}

		return itemCommands.stream()
				.sorted(Comparator.comparing(OrderItemCommand::productId))
				.toList();
	}

	private String computeRequestHash(List<OrderItemCommand> sortedCommands) {
		String canonicalPayload = sortedCommands.stream()
				.map(cmd -> cmd.productId() + ":" + cmd.quantity())
				.collect(Collectors.joining(";"));
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hashBytes = digest.digest(canonicalPayload.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hashBytes);
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 algorithm not available", ex);
		}
	}

	private Order verifyMatchingPayload(Order existingOrder, String expectedRequestHash) {
		if (!existingOrder.getRequestHash().equals(expectedRequestHash)) {
			throw new IdempotencyKeyConflictException(existingOrder.getIdempotencyKey());
		}
		return existingOrder;
	}

	private Order createOrderWithPessimisticLock(
			String idempotencyKey,
			String requestHash,
			List<OrderItemCommand> sortedCommands
	) {
		Optional<Order> existing = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
		if (existing.isPresent()) {
			return verifyMatchingPayload(existing.get(), requestHash);
		}

		Order order = new Order(idempotencyKey, requestHash);
		for (OrderItemCommand command : sortedCommands) {
			Product product = productRepository.findById(command.productId())
					.orElseThrow(() -> new ProductNotFoundException(command.productId()));
			Stock stock = stockRepository.findByIdForUpdate(command.productId())
					.orElseThrow(() -> new ProductNotFoundException(command.productId()));

			if (stock.getQuantity() < command.quantity()) {
				Optional<Order> createdConcurrently = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
				if (createdConcurrently.isPresent()) {
					return verifyMatchingPayload(createdConcurrently.get(), requestHash);
				}
				throw new InsufficientStockException(
						command.productId(),
						command.quantity(),
						stock.getQuantity()
				);
			}

			stock.reserve(command.quantity());
			order.addItem(product, command.quantity());
		}

		Order savedOrder = orderRepository.saveAndFlush(order);
		recordReservedMovements(savedOrder, sortedCommands);
		return savedOrder;
	}

	private Order createOrderOptimistically(
			String idempotencyKey,
			String requestHash,
			List<OrderItemCommand> sortedCommands
	) {
		Optional<Order> existing = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
		if (existing.isPresent()) {
			return verifyMatchingPayload(existing.get(), requestHash);
		}

		Order order = new Order(idempotencyKey, requestHash);
		for (OrderItemCommand command : sortedCommands) {
			Product product = productRepository.findById(command.productId())
					.orElseThrow(() -> new ProductNotFoundException(command.productId()));
			Stock stock = stockRepository.findById(command.productId())
					.orElseThrow(() -> new ProductNotFoundException(command.productId()));

			if (stock.getQuantity() < command.quantity()) {
				Optional<Order> createdConcurrently = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
				if (createdConcurrently.isPresent()) {
					return verifyMatchingPayload(createdConcurrently.get(), requestHash);
				}
				throw new InsufficientStockException(
						command.productId(),
						command.quantity(),
						stock.getQuantity()
				);
			}

			stock.reserve(command.quantity());
			order.addItem(product, command.quantity());
		}

		Order savedOrder = orderRepository.saveAndFlush(order);
		recordReservedMovements(savedOrder, sortedCommands);
		return savedOrder;
	}

	private Order createOrderAtomically(
			String idempotencyKey,
			String requestHash,
			List<OrderItemCommand> sortedCommands
	) {
		Optional<Order> existing = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
		if (existing.isPresent()) {
			return verifyMatchingPayload(existing.get(), requestHash);
		}

		Order order = new Order(idempotencyKey, requestHash);
		for (OrderItemCommand command : sortedCommands) {
			Product product = productRepository.findById(command.productId())
					.orElseThrow(() -> new ProductNotFoundException(command.productId()));

			int updatedRows = stockRepository.reserveStockAtomically(command.productId(), command.quantity());
			if (updatedRows == 0) {
				Optional<Order> createdConcurrently = orderRepository.findByIdempotencyKeyWithItems(idempotencyKey);
				if (createdConcurrently.isPresent()) {
					return verifyMatchingPayload(createdConcurrently.get(), requestHash);
				}
				Stock stock = stockRepository.findById(command.productId())
						.orElseThrow(() -> new ProductNotFoundException(command.productId()));
				throw new InsufficientStockException(
						command.productId(),
						command.quantity(),
						stock.getQuantity()
				);
			}

			order.addItem(product, command.quantity());
		}

		Order savedOrder = orderRepository.saveAndFlush(order);
		recordReservedMovements(savedOrder, sortedCommands);
		return savedOrder;
	}

	private void recordReservedMovements(Order savedOrder, List<OrderItemCommand> sortedCommands) {
		List<StockMovement> movements = sortedCommands.stream()
				.map(command -> StockMovement.reserved(command.productId(), savedOrder.getId(), command.quantity()))
				.toList();
		stockMovementRepository.saveAll(movements);
	}

	@Transactional(readOnly = true)
	public Order getOrder(Long orderId) {
		return orderRepository.findByIdWithItems(orderId)
				.orElseThrow(() -> new OrderNotFoundException(orderId));
	}

	@Transactional
	public Order confirmOrder(Long orderId) {
		orderRepository.findByIdForUpdate(orderId)
				.orElseThrow(() -> new OrderNotFoundException(orderId));
		Order order = orderRepository.findByIdWithItems(orderId)
				.orElseThrow(() -> new OrderNotFoundException(orderId));
		order.confirm();
		return order;
	}

	@Transactional
	public Order cancelOrder(Long orderId) {
		orderRepository.findByIdForUpdate(orderId)
				.orElseThrow(() -> new OrderNotFoundException(orderId));
		Order order = orderRepository.findByIdWithItems(orderId)
				.orElseThrow(() -> new OrderNotFoundException(orderId));
		order.cancel();

		List<OrderItem> sortedItems = order.getItems().stream()
				.sorted(Comparator.comparing(item -> item.getProduct().getId()))
				.toList();

		for (OrderItem item : sortedItems) {
			Long productId = item.getProduct().getId();
			Stock stock = stockRepository.findByIdForUpdate(productId)
					.orElseThrow(() -> new ProductNotFoundException(productId));
			stock.release(item.getQuantity());
			stockMovementRepository.save(StockMovement.released(productId, order.getId(), item.getQuantity()));
		}

		return order;
	}
}
