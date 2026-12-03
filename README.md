# StockFlow

[![CI](https://github.com/hamoudmohammed/stockflow/actions/workflows/ci.yml/badge.svg)](https://github.com/hamoudmohammed/stockflow/actions/workflows/ci.yml)

An inventory and order management backend built with **Java 21** and **Spring Boot**, focused on backend engineering depth rather than boilerplate CRUD: **concurrency control, database locking, ACID transactions, explicit order state transitions, and idempotency**.

---

## Core Engineering Goals (v1.0)

- **Preventing Overselling Under Concurrency**: Reproducing a real race condition (10 units in stock, 100 concurrent orders of 1 unit each) against PostgreSQL via Testcontainers, then implementing and benchmarking multiple concurrency control strategies.
- **Transactional Integrity**: Atomic multi-item stock reservation with full rollback if any item has insufficient stock, backed by database-level `CHECK (quantity >= 0)` constraints.
- **Explicit Order State Machine**: Enforced state transitions with strict rejection of invalid transitions (e.g., confirming a cancelled order or cancelling a delivered order).
- **Idempotent Order Creation**: Preventing duplicate orders via unique `idempotency_key` constraints, safe retry handling, and SHA-256 request payload hash validation (`409 Conflict` on key reuse with mismatched items).
- **Inventory Audit Ledger**: Atomic `stock_movement` entries (`RECEIVED`, `RESERVED`, `RELEASED`) recorded in the same transaction as every stock change.
- **Production-Grade Persistence Setup**: Schema managed exclusively by **Flyway** (`spring.jpa.hibernate.ddl-auto=validate`, `spring.jpa.open-in-view=false`), tested against real **PostgreSQL 16** containers rather than H2.

---

## Tech Stack

- **Language & Framework**: Java 21 (LTS), Spring Boot, Maven Wrapper (`mvnw`)
- **Database & Migrations**: PostgreSQL 16, Spring Data JPA (Hibernate), Flyway
- **Testing**: JUnit 5, Mockito, Testcontainers (PostgreSQL)
- **API Documentation**: OpenAPI / Swagger *(planned in v1.0)*
- **CI**: GitHub Actions (`./mvnw verify`)

---

## Architecture & Domain Model

Simple, maintainable layered architecture: `Controller -> Service -> Repository -> PostgreSQL`.

### Order State Machine

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> CONFIRMED
    CREATED --> CANCELLED
    CONFIRMED --> CANCELLED
    CONFIRMED --> SHIPPED : later
```

- Cancelling an order restores reserved stock **exactly once**.
- Invalid state transitions are rejected explicitly.

### Planned API Endpoints (v1.0)

| Method | Endpoint | Description |
| :--- | :--- | :--- |
| `POST` | `/products` | Create a new product |
| `GET` | `/products` | List all products |
| `GET` | `/products/{id}` | Get product details |
| `POST` | `/stock/{id}/receive` | Receive incoming stock for a product |
| `GET` | `/stock/{id}` | Get current stock level |
| `GET` | `/stock/{id}/movements` | Get chronological stock movement audit ledger |
| `POST` | `/orders` | Create an order and reserve stock (idempotent) |
| `GET` | `/orders/{id}` | Get order details and status |
| `POST` | `/orders/{id}/confirm` | Confirm a created order |
| `POST` | `/orders/{id}/cancel` | Cancel an order and restore reserved stock |

---

## Concurrency Experiment (10 Units vs. 100 Concurrent Orders)

> Measured against **PostgreSQL 16** (Testcontainers) with 100 concurrent requests across 32 threads competing for 10 units of a single product (`OrderConcurrencyIntegrationTest`).

| Strategy | Execution Time | Succeeded (Expected: 10) | Rejected (Expected: 90) | Final Stock (Expected: 0) | Overselling? |
| :--- | :---: | :---: | :---: | :---: | :---: |
| 1. Optimistic Locking (`@Version` + retries, `maxRetries=25`) | 1091 ms | 10 | 90 | 0 | No |
| 2. Pessimistic Locking (`PESSIMISTIC_WRITE`) *(default)* | 881 ms | 10 | 90 | 0 | No |
| 3. Atomic SQL Update (`UPDATE ... WHERE quantity >= :qty`) | 1528 ms | 10 | 90 | 0 | No |

---

## Running Locally

### Prerequisites
- **JDK 21**
- **Docker** (for Testcontainers and local PostgreSQL)

### Run Tests (Testcontainers + PostgreSQL)
```bash
./mvnw verify
```
*(On Windows PowerShell: `.\mvnw.cmd verify`)*

### Run Application Locally
1. Start local PostgreSQL:
   ```bash
   docker compose up -d
   ```
2. Start the Spring Boot application:
   ```bash
   ./mvnw spring-boot:run
   ```
3. Stop PostgreSQL when done:
   ```bash
   docker compose down
   ```
