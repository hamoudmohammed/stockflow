package com.stockflow.order;

public class InvalidOrderStateTransitionException extends RuntimeException {

	public InvalidOrderStateTransitionException(Long orderId, OrderStatus from, OrderStatus to) {
		super("Cannot transition order " + orderId + " from " + from + " to " + to);
	}
}
