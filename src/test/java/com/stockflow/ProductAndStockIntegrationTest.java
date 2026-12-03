package com.stockflow;

import com.stockflow.order.OrderRepository;
import com.stockflow.product.ProductRepository;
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

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class ProductAndStockIntegrationTest {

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
	void createProductInitializesStockAtZero() throws Exception {
		long productId = createProduct("SKU-100", "Mechanical Keyboard", "129.99");

		mockMvc.perform(get("/products/{id}", productId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(productId))
				.andExpect(jsonPath("$.sku").value("SKU-100"))
				.andExpect(jsonPath("$.name").value("Mechanical Keyboard"))
				.andExpect(jsonPath("$.price").value(129.99))
				.andExpect(jsonPath("$.createdAt").isNotEmpty());

		mockMvc.perform(get("/stock/{id}", productId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.productId").value(productId))
				.andExpect(jsonPath("$.quantity").value(0));
	}

	@Test
	void getAllProductsReturnsCreatedProducts() throws Exception {
		createProduct("SKU-201", "Mouse", "49.50");
		createProduct("SKU-202", "Monitor", "299.00");

		mockMvc.perform(get("/products"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(2)));
	}

	@Test
	void createProductWithDuplicateSkuReturnsConflict() throws Exception {
		createProduct("SKU-DUP", "Laptop", "999.00");

		mockMvc.perform(post("/products")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"sku": "SKU-DUP",
									"name": "Another Laptop",
									"price": 1099.00
								}
								"""))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.title").value("Duplicate SKU"));
	}

	@Test
	void createProductWithInvalidInputReturnsBadRequest() throws Exception {
		mockMvc.perform(post("/products")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"sku": "",
									"name": "Valid Name",
									"price": -5.00
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.title").value("Validation Failed"))
				.andExpect(jsonPath("$.errors.sku").isNotEmpty())
				.andExpect(jsonPath("$.errors.price").isNotEmpty());
	}

	@Test
	void getNonExistentProductReturnsNotFound() throws Exception {
		mockMvc.perform(get("/products/{id}", 999999L))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.title").value("Product Not Found"));
	}

	@Test
	void receiveStockIncreasesQuantity() throws Exception {
		long productId = createProduct("SKU-STK", "USB-C Hub", "39.99");

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 25
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.productId").value(productId))
				.andExpect(jsonPath("$.quantity").value(25));

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 10
								}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(35));

		mockMvc.perform(get("/stock/{id}", productId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.quantity").value(35));
	}

	@Test
	void receiveStockWithNonPositiveQuantityReturnsBadRequest() throws Exception {
		long productId = createProduct("SKU-NEG", "HDMI Cable", "12.00");

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 0
								}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.title").value("Validation Failed"))
				.andExpect(jsonPath("$.errors.quantity").isNotEmpty());
	}

	@Test
	void receiveStockForNonExistentProductReturnsNotFound() throws Exception {
		mockMvc.perform(post("/stock/{id}/receive", 999999L)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 5
								}
								"""))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.title").value("Product Not Found"));
	}

	@Test
	void getStockMovementsReturnsReceivedHistoryAndNotFoundForUnknownProduct() throws Exception {
		long productId = createProduct("SKU-MOV", "NVMe SSD", "119.00");

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 12
								}
								"""))
				.andExpect(status().isOk());

		mockMvc.perform(post("/stock/{id}/receive", productId)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
									"quantity": 8
								}
								"""))
				.andExpect(status().isOk());

		mockMvc.perform(get("/stock/{id}/movements", productId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$", hasSize(2)))
				.andExpect(jsonPath("$[0].type").value("RECEIVED"))
				.andExpect(jsonPath("$[0].quantityDelta").value(12))
				.andExpect(jsonPath("$[0].orderId").isEmpty())
				.andExpect(jsonPath("$[1].type").value("RECEIVED"))
				.andExpect(jsonPath("$[1].quantityDelta").value(8))
				.andExpect(jsonPath("$[1].orderId").isEmpty());

		mockMvc.perform(get("/stock/{id}/movements", 999999L))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.title").value("Product Not Found"));
	}

	private long createProduct(String sku, String name, String price) throws Exception {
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

		JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
		return json.get("id").asLong();
	}
}
