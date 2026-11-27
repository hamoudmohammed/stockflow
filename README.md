# StockFlow

[![CI](https://github.com/hamoudmohammed/stockflow/actions/workflows/ci.yml/badge.svg)](https://github.com/hamoudmohammed/stockflow/actions/workflows/ci.yml)

An inventory and order management backend built with **Java 21** and **Spring Boot**, focused on backend engineering depth rather than boilerplate CRUD: **concurrency control, database locking, ACID transactions, explicit order state transitions, and idempotency**.

---

## Core Engineering Goals (v1.0)

- **Preventing Overselling Under Concurrency**: Reproducing a real race condition (10 units in stock, 100 concurrent orders of 1 unit each) against PostgreSQL via Testcontainers, then implementing and benchmarking multiple concurrency control strategies.
- **Transactional Integrity**: Atomic multi-item stock reservation with full rollback if any item has insufficient stock, backed by database-level `CHECK (quantity >= 0)` constraints.
- **Explicit Order State Machine**: Enforced state transitions with strict rejection of invalid transitions (e.g., confirming a cancelled order or cancelling a delivered order).
- **Idempotent Order Creation**: Preventing duplicate orders via unique `idempotency_key` constraints and safe retry handling.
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
| `POST` | `/orders` | Create an order and reserve stock (idempotent) |
| `GET` | `/orders/{id}` | Get order details and status |
| `POST` | `/orders/{id}/confirm` | Confirm a created order |
| `POST` | `/orders/{id}/cancel` | Cancel an order and restore reserved stock |

---

## Concurrency Experiment (10 Units vs. 100 Concurrent Orders)

> *In progress — real measurements will be recorded here once the concurrency benchmark tests are completed.*

| Strategy | Execution Time | Succeeded (Expected: 10) | Rejected (Expected: 90) | Final Stock (Expected: 0) | Overselling? |
| :--- | :---: | :---: | :---: | :---: | :---: |
| 1. No Concurrency Control (`@Transactional` only) | _TBD_ | _TBD_ | _TBD_ | _TBD_ | _TBD_ |
| 2. Optimistic Locking (`@Version` + retries) | _TBD_ | _TBD_ | _TBD_ | _TBD_ | _TBD_ |
| 3. Pessimistic Locking (`PESSIMISTIC_WRITE`) | _TBD_ | _TBD_ | _TBD_ | _TBD_ | _TBD_ |
| 4. Atomic SQL Update *(optional)* | _TBD_ | _TBD_ | _TBD_ | _TBD_ | _TBD_ |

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
