package com.stockflow.order;

import com.stockflow.product.Product;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStateMachineTest {

	@Test
	void newOrderStartsCreatedAndCalculatesTotalAmount() {
		Product keyboard = new Product("SKU-1", "Keyboard", new BigDecimal("100.00"));
		Product mouse = new Product("SKU-2", "Mouse", new BigDecimal("25.50"));

		Order order = new Order("idem-1", "hash-1");
		order.addItem(keyboard, 2);
		order.addItem(mouse, 3);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.CREATED);
		assertThat(order.getTotalAmount()).isEqualByComparingTo("276.50");
	}

	@Test
	void createdOrderCanBeConfirmedAndThenCancelled() {
		Order order = new Order("idem-2", "hash-2");

		order.confirm();
		assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);

		order.cancel();
		assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
	}

	@Test
	void cancelledOrderCannotBeConfirmedOrCancelledAgain() {
		Order order = new Order("idem-3", "hash-3");
		order.cancel();

		assertThatThrownBy(order::confirm)
				.isInstanceOf(InvalidOrderStateTransitionException.class);
		assertThatThrownBy(order::cancel)
				.isInstanceOf(InvalidOrderStateTransitionException.class);
	}

	@Test
	void confirmedOrderCannotBeConfirmedTwice() {
		Order order = new Order("idem-4", "hash-4");
		order.confirm();

		assertThatThrownBy(order::confirm)
				.isInstanceOf(InvalidOrderStateTransitionException.class);
	}
}
