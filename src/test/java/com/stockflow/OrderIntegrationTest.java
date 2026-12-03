package com.stockflow;

import com.stockflow.order.OrderRepository;
import com.stockflow.product.ProductRepository;
import com.stockflow.stock.StockMovement;
import com.stockflow.stock.StockMovementRepository;
import com.stockflow.stock.StockRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class OrderIntegrationTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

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
	void createOrderReservesStockAndCalculatesTotal() throws Exception {
		long p1 = createProductWithStock("ORD-SKU-1", "Keyboard", "100.00", 10);
		long p2 = createProductWithStock("ORD-SKU-2", "Mouse", "50.00", 5);

		MvcResult result = mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "order-key-1",
									"items": [
										{ "productId": %d, "quantity": 2 },
										{ "productId": %d, "quantity": 3 }
									]
								}
								""".formatted(p1, p2)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.idempotencyKey").value("order-key-1"))
				.andExpect(jsonPath("$.status").value("CREATED"))
				.andExpect(jsonPath("$.totalAmount").value(350.00))
				.andExpect(jsonPath("$.items", hasSize(2)))
				.andReturn();

		long orderId = extractId(result);

		mockMvc.perform(get("/orders/{id}", orderId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(orderId))
				.andExpect(jsonPath("$.status").value("CREATED"));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(8));

		mockMvc.perform(get("/stock/{id}", p2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(2));
	}

	@Test
	void createOrderWithInsufficientStockRollsBackEntireTransaction() throws Exception {
		long p1 = createProductWithStock("ORD-RB-1", "Monitor", "300.00", 10);
		long p2 = createProductWithStock("ORD-RB-2", "Webcam", "80.00", 1);

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "order-rollback-1",
									"items": [
										{ "productId": %d, "quantity": 4 },
										{ "productId": %d, "quantity": 2 }
									]
								}
								""".formatted(p1, p2)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Insufficient Stock"));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(10));

		mockMvc.perform(get("/stock/{id}", p2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(1));
	}

	@Test
	void createOrderIsIdempotentByKey() throws Exception {
		long p1 = createProductWithStock("ORD-IDEM-1", "SSD", "120.00", 10);

		String payload = """
				{
					"idempotencyKey": "same-key-123",
					"items": [
						{ "productId": %d, "quantity": 3 }
					]
				}
				""".formatted(p1);

		MvcResult first = mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload))
				.andExpect(status().isCreated())
				.andReturn();

		long firstId = extractId(first);

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content(payload))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(firstId));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(7));
	}

	@Test
	void createOrderWithSameIdempotencyKeyAndReorderedItemsIsIdempotent() throws Exception {
		long p1 = createProductWithStock("ORD-IDEM-ORD-1", "SSD", "120.00", 10);
		long p2 = createProductWithStock("ORD-IDEM-ORD-2", "RAM", "80.00", 10);

		MvcResult first = mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "reordered-key-1",
									"items": [
										{ "productId": %d, "quantity": 2 },
										{ "productId": %d, "quantity": 1 }
									]
								}
								""".formatted(p1, p2)))
				.andExpect(status().isCreated())
				.andReturn();

		long firstId = extractId(first);

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "reordered-key-1",
									"items": [
										{ "productId": %d, "quantity": 1 },
										{ "productId": %d, "quantity": 2 }
									]
								}
								""".formatted(p2, p1)))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.id").value(firstId));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(8));
		mockMvc.perform(get("/stock/{id}", p2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(9));
	}

	@Test
	void createOrderWithSameIdempotencyKeyAndDifferentPayloadReturnsConflict() throws Exception {
		long p1 = createProductWithStock("ORD-IDEM-CONF-1", "GPU", "500.00", 10);

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "conflict-key-1",
									"items": [
										{ "productId": %d, "quantity": 2 }
									]
								}
								""".formatted(p1)))
				.andExpect(status().isCreated());

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "conflict-key-1",
									"items": [
										{ "productId": %d, "quantity": 5 }
									]
								}
								""".formatted(p1)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Idempotency Key Conflict"));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(8));
	}

	@Test
	void confirmAndCancelOrderTransitionsAndRestoresStockOnce() throws Exception {
		long p1 = createProductWithStock("ORD-SM-1", "Headset", "90.00", 10);

		MvcResult created = mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "order-sm-1",
									"items": [
										{ "productId": %d, "quantity": 4 }
									]
								}
								""".formatted(p1)))
				.andExpect(status().isCreated())
				.andReturn();

		long orderId = extractId(created);

		mockMvc.perform(post("/orders/{id}/confirm", orderId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED"));

		mockMvc.perform(post("/orders/{id}/cancel", orderId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(10));

		mockMvc.perform(post("/orders/{id}/cancel", orderId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Invalid Order State Transition"));

		mockMvc.perform(post("/orders/{id}/confirm", orderId))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Invalid Order State Transition"));

		mockMvc.perform(get("/stock/{id}", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(10));
	}

	@Test
	void getNonExistentOrderReturnsNotFound() throws Exception {
		mockMvc.perform(get("/orders/{id}", 999999L))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.title").value("Order Not Found"));
	}

	@Test
	void stockMovementsTrackReceiveReserveCancelAndMatchCurrentStock() throws Exception {
		long p1 = createProductWithStock("MOV-ORD-1", "Dock", "150.00", 10);

		MvcResult created = mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "mov-order-1",
									"items": [
										{ "productId": %d, "quantity": 4 }
									]
								}
								""".formatted(p1)))
				.andExpect(status().isCreated())
				.andReturn();

		long orderId = extractId(created);

		mockMvc.perform(post("/orders/{id}/cancel", orderId))
				.andExpect(status().isOk());

		mockMvc.perform(get("/stock/{id}/movements", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(3)))
				.andExpect(jsonPath("$[0].type").value("RECEIVED"))
				.andExpect(jsonPath("$[0].quantityDelta").value(10))
				.andExpect(jsonPath("$[0].orderId").isEmpty())
				.andExpect(jsonPath("$[1].type").value("RESERVED"))
				.andExpect(jsonPath("$[1].quantityDelta").value(-4))
				.andExpect(jsonPath("$[1].orderId").value(orderId))
				.andExpect(jsonPath("$[2].type").value("RELEASED"))
				.andExpect(jsonPath("$[2].quantityDelta").value(4))
				.andExpect(jsonPath("$[2].orderId").value(orderId));

		int ledgerSum = stockMovementRepository.findByProductIdOrderByCreatedAtAscIdAsc(p1).stream()
				.mapToInt(StockMovement::getQuantityDelta)
				.sum();
		assertThat(ledgerSum).isEqualTo(10);
	}

	@Test
	void failedOrderRollsBackStockMovementsToo() throws Exception {
		long p1 = createProductWithStock("MOV-RB-1", "Speaker", "75.00", 10);
		long p2 = createProductWithStock("MOV-RB-2", "Mic", "60.00", 1);

		mockMvc.perform(post("/orders")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"idempotencyKey": "mov-rollback-1",
									"items": [
										{ "productId": %d, "quantity": 3 },
										{ "productId": %d, "quantity": 5 }
									]
								}
								""".formatted(p1, p2)))
				.andExpect(status().isConflict());

		mockMvc.perform(get("/stock/{id}/movements", p1))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].type").value("RECEIVED"));

		mockMvc.perform(get("/stock/{id}/movements", p2))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(1)))
				.andExpect(jsonPath("$[0].type").value("RECEIVED"));
	}

	private long createProductWithStock(String sku, String name, String price, int quantity) throws Exception {
		MvcResult result = mockMvc.perform(post("/products")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"sku": "%s",
									"name": "%s",
									"price": %s
								}
								""".formatted(sku, name, price)))
				.andExpect(status().isCreated())
				.andReturn();

		long productId = extractId(result);

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": %d
								}
								""".formatted(quantity)))
				.andExpect(status().isOk());

		return productId;
	}

	private long extractId(MvcResult result) throws Exception {
		JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
		return json.get("id").asLong();
	}
}
