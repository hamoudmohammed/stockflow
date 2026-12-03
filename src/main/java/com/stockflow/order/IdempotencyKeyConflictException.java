package com.stockflow.order;

public class IdempotencyKeyConflictException extends RuntimeException {

	private final String idempotencyKey;

	public IdempotencyKeyConflictException(String idempotencyKey) {
		super("Idempotency key '" + idempotencyKey + "' was already used with a different request payload");
		this.idempotencyKey = idempotencyKey;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}
}
