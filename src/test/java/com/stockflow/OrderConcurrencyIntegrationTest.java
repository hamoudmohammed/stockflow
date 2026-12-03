package com.stockflow;

import com.stockflow.order.IdempotencyKeyConflictException;
import com.stockflow.order.InsufficientStockException;
import com.stockflow.order.InvalidOrderStateTransitionException;
import com.stockflow.order.Order;
import com.stockflow.order.OrderRepository;
import com.stockflow.order.OrderService;
import com.stockflow.order.OrderService.OrderItemCommand;
import com.stockflow.order.OrderStatus;
import com.stockflow.product.Product;
import com.stockflow.product.ProductRepository;
import com.stockflow.product.ProductService;
import com.stockflow.stock.StockMovement;
import com.stockflow.stock.StockMovementRepository;
import com.stockflow.stock.StockRepository;
import com.stockflow.stock.StockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class OrderConcurrencyIntegrationTest {

	private static final Logger log = LoggerFactory.getLogger(OrderConcurrencyIntegrationTest.class);

	@Autowired
	private ProductService productService;

	@Autowired
	private StockService stockService;

	@Autowired
	private OrderService orderService;

	@Autowired
	private StockMovementRepository stockMovementRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private StockRepository stockRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void cleanDatabase() {
		stockMovementRepository.deleteAll();
		orderRepository.deleteAll();
		stockRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	void concurrentOrdersNeverOversellAvailableStock() throws InterruptedException {
		int initialStock = 10;
		int concurrentRequests = 100;
		int threadPoolSize = 32;

		Product product = productService.createProduct("CONC-SKU-1", "Limited GPU", new BigDecimal("999.99"));
		stockService.receiveStock(product.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(threadPoolSize);
		CountDownLatch readyLatch = new CountDownLatch(threadPoolSize);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		AtomicInteger succeeded = new AtomicInteger();
		AtomicInteger insufficientStock = new AtomicInteger();
		AtomicInteger optimisticLockFailures = new AtomicInteger();
		AtomicInteger otherFailures = new AtomicInteger();

		long startNanos = System.nanoTime();
		for (int i = 0; i < concurrentRequests; i++) {
			final int index = i;
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					orderService.createOrder(
							"conc-order-" + index,
							List.of(new OrderItemCommand(product.getId(), 1))
					);
					succeeded.incrementAndGet();
				} catch (InsufficientStockException e) {
					insufficientStock.incrementAndGet();
				} catch (ObjectOptimisticLockingFailureException e) {
					optimisticLockFailures.incrementAndGet();
				} catch (Exception e) {
					otherFailures.incrementAndGet();
					log.warn("Unexpected error during concurrent order {}: {}", index, e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
		int finalStock = stockService.getStock(product.getId()).getQuantity();

		log.info(
				"Concurrency test finished in {} ms | succeeded={} | insufficientStock={} | optimisticLockFailures={} | otherFailures={} | finalStock={}",
				elapsedMs,
				succeeded.get(),
				insufficientStock.get(),
				optimisticLockFailures.get(),
				otherFailures.get(),
				finalStock
		);

		assertThat(otherFailures.get()).isZero();
		assertThat(optimisticLockFailures.get()).isZero();
		assertThat(succeeded.get()).isEqualTo(initialStock);
		assertThat(insufficientStock.get()).isEqualTo(concurrentRequests - initialStock);
		assertThat(finalStock).isZero();
		assertThat(orderRepository.count()).isEqualTo(initialStock);

		List<StockMovement> movements = stockMovementRepository.findByProductIdOrderByCreatedAtAscIdAsc(product.getId());
		assertThat(movements).hasSize(initialStock + 1);
		assertThat(movements.stream().mapToInt(StockMovement::getQuantityDelta).sum()).isEqualTo(finalStock);
	}

	@Test
	void concurrentMultiItemOrdersInOppositeOrderDoNotDeadlock() throws InterruptedException {
		int initialStock = 20;
		int concurrentRequests = 20;
		int threadPoolSize = 16;

		Product p1 = productService.createProduct("DL-SKU-1", "CPU", new BigDecimal("400.00"));
		Product p2 = productService.createProduct("DL-SKU-2", "Motherboard", new BigDecimal("250.00"));
		stockService.receiveStock(p1.getId(), initialStock);
		stockService.receiveStock(p2.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(threadPoolSize);
		CountDownLatch readyLatch = new CountDownLatch(threadPoolSize);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		AtomicInteger succeeded = new AtomicInteger();
		AtomicInteger failures = new AtomicInteger();

		for (int i = 0; i < concurrentRequests; i++) {
			final int index = i;
			List<OrderItemCommand> items = (index % 2 == 0)
					? List.of(new OrderItemCommand(p1.getId(), 1), new OrderItemCommand(p2.getId(), 1))
					: List.of(new OrderItemCommand(p2.getId(), 1), new OrderItemCommand(p1.getId(), 1));

			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					orderService.createOrder("dl-order-" + index, items);
					succeeded.incrementAndGet();
				} catch (Exception e) {
					failures.incrementAndGet();
					log.warn("Unexpected error during multi-item concurrent order {}: {}", index, e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		assertThat(failures.get()).isZero();
		assertThat(succeeded.get()).isEqualTo(concurrentRequests);
		assertThat(stockService.getStock(p1.getId()).getQuantity()).isZero();
		assertThat(stockService.getStock(p2.getId()).getQuantity()).isZero();
	}

	@Test
	void concurrentCancelRequestsRestoreStockExactlyOnce() throws InterruptedException {
		int initialStock = 10;
		int orderQuantity = 4;
		int concurrentRequests = 16;

		Product product = productService.createProduct("CANCEL-SKU-1", "SSD 2TB", new BigDecimal("199.99"));
		stockService.receiveStock(product.getId(), initialStock);

		Order order = orderService.createOrder(
				"cancel-conc-order-1",
				List.of(new OrderItemCommand(product.getId(), orderQuantity))
		);
		assertThat(stockService.getStock(product.getId()).getQuantity()).isEqualTo(initialStock - orderQuantity);

		ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
		CountDownLatch readyLatch = new CountDownLatch(concurrentRequests);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		AtomicInteger succeeded = new AtomicInteger();
		AtomicInteger invalidTransitions = new AtomicInteger();
		AtomicInteger otherFailures = new AtomicInteger();

		for (int i = 0; i < concurrentRequests; i++) {
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					orderService.cancelOrder(order.getId());
					succeeded.incrementAndGet();
				} catch (InvalidOrderStateTransitionException e) {
					invalidTransitions.incrementAndGet();
				} catch (Exception e) {
					otherFailures.incrementAndGet();
					log.warn("Unexpected error during concurrent cancel: {}", e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		assertThat(otherFailures.get()).isZero();
		assertThat(succeeded.get()).isEqualTo(1);
		assertThat(invalidTransitions.get()).isEqualTo(concurrentRequests - 1);
		assertThat(orderService.getOrder(order.getId()).getStatus()).isEqualTo(OrderStatus.CANCELLED);
		assertThat(stockService.getStock(product.getId()).getQuantity()).isEqualTo(initialStock);
	}

	@Test
	void concurrentDuplicateIdempotencyKeysCreateSingleOrderAndReserveStockOnce() throws InterruptedException {
		int initialStock = 10;
		int orderQuantity = 3;
		int concurrentRequests = 16;
		String sharedIdempotencyKey = "idem-concurrent-key-1";

		Product product = productService.createProduct("IDEM-SKU-1", "Mechanical Keyboard", new BigDecimal("149.99"));
		stockService.receiveStock(product.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
		CountDownLatch readyLatch = new CountDownLatch(concurrentRequests);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		Set<Long> returnedOrderIds = ConcurrentHashMap.newKeySet();
		AtomicInteger failures = new AtomicInteger();

		for (int i = 0; i < concurrentRequests; i++) {
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					Order order = orderService.createOrder(
							sharedIdempotencyKey,
							List.of(new OrderItemCommand(product.getId(), orderQuantity))
					);
					returnedOrderIds.add(order.getId());
				} catch (Exception e) {
					failures.incrementAndGet();
					log.warn("Unexpected error during concurrent idempotent order: {}", e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		assertThat(failures.get()).isZero();
		assertThat(returnedOrderIds).hasSize(1);
		assertThat(orderRepository.count()).isEqualTo(1);
		assertThat(stockService.getStock(product.getId()).getQuantity()).isEqualTo(initialStock - orderQuantity);
	}

	@Test
	void concurrentSameIdempotencyKeyWithDifferentPayloadsCreatesOneOrderAndRejectsConflicts() throws InterruptedException {
		int initialStock = 10;
		int concurrentRequests = 16;
		String sharedIdempotencyKey = "idem-conflict-concurrent-1";

		Product product = productService.createProduct("IDEM-CONF-SKU-1", "GPU", new BigDecimal("799.99"));
		stockService.receiveStock(product.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(concurrentRequests);
		CountDownLatch readyLatch = new CountDownLatch(concurrentRequests);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		Set<Long> returnedOrderIds = ConcurrentHashMap.newKeySet();
		AtomicInteger conflicts = new AtomicInteger();
		AtomicInteger otherFailures = new AtomicInteger();

		for (int i = 0; i < concurrentRequests; i++) {
			final int quantity = (i % 2 == 0) ? 2 : 3;
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					Order order = orderService.createOrder(
							sharedIdempotencyKey,
							List.of(new OrderItemCommand(product.getId(), quantity))
					);
					returnedOrderIds.add(order.getId());
				} catch (IdempotencyKeyConflictException e) {
					conflicts.incrementAndGet();
				} catch (Exception e) {
					otherFailures.incrementAndGet();
					log.warn("Unexpected error during concurrent idempotency conflict test: {}", e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		assertThat(otherFailures.get()).isZero();
		assertThat(returnedOrderIds).hasSize(1);
		assertThat(conflicts.get()).isEqualTo(concurrentRequests / 2);
		assertThat(orderRepository.count()).isEqualTo(1);

		Order createdOrder = orderService.getOrder(returnedOrderIds.iterator().next());
		int reservedQuantity = createdOrder.getItems().getFirst().getQuantity();
		assertThat(stockService.getStock(product.getId()).getQuantity()).isEqualTo(initialStock - reservedQuantity);
	}

	@Test
	void optimisticLockingWithRetriesNeverOversellsAvailableStock() throws InterruptedException {
		int initialStock = 10;
		int concurrentRequests = 100;
		int threadPoolSize = 32;
		int maxRetries = 25;

		Product product = productService.createProduct("OPT-SKU-1", "Limited GPU (Optimistic)", new BigDecimal("999.99"));
		stockService.receiveStock(product.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(threadPoolSize);
		CountDownLatch readyLatch = new CountDownLatch(threadPoolSize);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		AtomicInteger succeeded = new AtomicInteger();
		AtomicInteger insufficientStock = new AtomicInteger();
		AtomicInteger optimisticLockFailures = new AtomicInteger();
		AtomicInteger otherFailures = new AtomicInteger();

		long startNanos = System.nanoTime();
		for (int i = 0; i < concurrentRequests; i++) {
			final int index = i;
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					orderService.createOrderWithOptimisticLocking(
							"opt-order-" + index,
							List.of(new OrderItemCommand(product.getId(), 1)),
							maxRetries
					);
					succeeded.incrementAndGet();
				} catch (InsufficientStockException e) {
					insufficientStock.incrementAndGet();
				} catch (ObjectOptimisticLockingFailureException e) {
					optimisticLockFailures.incrementAndGet();
				} catch (Exception e) {
					otherFailures.incrementAndGet();
					log.warn("Unexpected error during optimistic concurrent order {}: {}", index, e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
		int finalStock = stockService.getStock(product.getId()).getQuantity();

		log.info(
				"Optimistic locking (maxRetries={}) finished in {} ms | succeeded={} | insufficientStock={} | optimisticLockFailures={} | otherFailures={} | finalStock={}",
				maxRetries,
				elapsedMs,
				succeeded.get(),
				insufficientStock.get(),
				optimisticLockFailures.get(),
				otherFailures.get(),
				finalStock
		);

		assertThat(otherFailures.get()).isZero();
		assertThat(optimisticLockFailures.get()).isZero();
		assertThat(succeeded.get()).isEqualTo(initialStock);
		assertThat(insufficientStock.get()).isEqualTo(concurrentRequests - initialStock);
		assertThat(finalStock).isZero();
		assertThat(orderRepository.count()).isEqualTo(initialStock);

		List<StockMovement> movements = stockMovementRepository.findByProductIdOrderByCreatedAtAscIdAsc(product.getId());
		assertThat(movements).hasSize(initialStock + 1);
		assertThat(movements.stream().mapToInt(StockMovement::getQuantityDelta).sum()).isEqualTo(finalStock);
	}

	@Test
	void atomicSqlUpdateNeverOversellsAvailableStock() throws InterruptedException {
		int initialStock = 10;
		int concurrentRequests = 100;
		int threadPoolSize = 32;

		Product product = productService.createProduct("ATOM-SKU-1", "Limited GPU (Atomic)", new BigDecimal("999.99"));
		stockService.receiveStock(product.getId(), initialStock);

		ExecutorService executor = Executors.newFixedThreadPool(threadPoolSize);
		CountDownLatch readyLatch = new CountDownLatch(threadPoolSize);
		CountDownLatch startLatch = new CountDownLatch(1);
		CountDownLatch doneLatch = new CountDownLatch(concurrentRequests);

		AtomicInteger succeeded = new AtomicInteger();
		AtomicInteger insufficientStock = new AtomicInteger();
		AtomicInteger otherFailures = new AtomicInteger();

		long startNanos = System.nanoTime();
		for (int i = 0; i < concurrentRequests; i++) {
			final int index = i;
			executor.submit(() -> {
				readyLatch.countDown();
				try {
					startLatch.await();
					orderService.createOrderWithAtomicUpdate(
							"atom-order-" + index,
							List.of(new OrderItemCommand(product.getId(), 1))
					);
					succeeded.incrementAndGet();
				} catch (InsufficientStockException e) {
					insufficientStock.incrementAndGet();
				} catch (Exception e) {
					otherFailures.incrementAndGet();
					log.warn("Unexpected error during atomic concurrent order {}: {}", index, e.getMessage());
				} finally {
					doneLatch.countDown();
				}
			});
		}

		assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
		startLatch.countDown();
		assertThat(doneLatch.await(30, TimeUnit.SECONDS)).isTrue();
		executor.shutdownNow();

		long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
		int finalStock = stockService.getStock(product.getId()).getQuantity();

		log.info(
				"Atomic SQL update finished in {} ms | succeeded={} | insufficientStock={} | otherFailures={} | finalStock={}",
				elapsedMs,
				succeeded.get(),
				insufficientStock.get(),
				otherFailures.get(),
				finalStock
		);

		assertThat(otherFailures.get()).isZero();
		assertThat(succeeded.get()).isEqualTo(initialStock);
		assertThat(insufficientStock.get()).isEqualTo(concurrentRequests - initialStock);
		assertThat(finalStock).isZero();
		assertThat(orderRepository.count()).isEqualTo(initialStock);

		List<StockMovement> movements = stockMovementRepository.findByProductIdOrderByCreatedAtAscIdAsc(product.getId());
		assertThat(movements).hasSize(initialStock + 1);
		assertThat(movements.stream().mapToInt(StockMovement::getQuantityDelta).sum()).isEqualTo(finalStock);
	}
}
