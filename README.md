# ERP Microservices

Spring Boot microservices for an ERP platform. Each service owns its database; services communicate over REST or RabbitMQ, never through shared tables or JPA relationships.

| Service | Port | Database | Communication |
|---|---|---|---|
| organization-service | 8081 | `erp_organization_db` | REST (consumed by supplier-service) |
| supplier-service | 8082 | `erp_supplier_db` | REST → organization-service |
| product-service | 8083 | `erp_product_db` | Publishes RabbitMQ events |
| inventory-service | 8084 | `erp_inventory_db` | Consumes RabbitMQ events |

Java 21 and Spring Boot 4.1.1 are used by every service.

## Product → Inventory event flow

```
POST /api/products
        │
        ▼
product-service ── save product + outbox event (one local transaction, own DB)
        │
        ▼
outbox worker ── after-commit notification + scheduled fallback
        │          publish stored event (publisher confirms + returns)
        │
        ▼
erp.events (topic exchange) ── routing key: product.created
        │
        ▼
inventory.product-created (durable queue)
        │
        ▼
inventory-service ── create inventory row (quantity 0)
```

No synchronous call exists between product-service and inventory-service. The outbox makes the database write and event publication reliable without coupling product creation to RabbitMQ availability. See [docs/transactional-outbox.md](docs/transactional-outbox.md) for details.

There is no shared Maven module, so `ProductCreatedEvent` is defined independently in each service with the same JSON shape:

```json
{
  "eventId": "6f1c9f1e-4d1a-4f0e-9f8a-2f6a1b7c8d90",
  "productId": 42,
  "eventType": "PRODUCT_CREATED",
  "occurredAt": "2026-11-07T10:15:30Z"
}
```

## RabbitMQ topology

| Entity | Name | Declared by | Notes |
|---|---|---|---|
| Exchange | `erp.events` | product-service and inventory-service | topic, durable |
| Routing key | `product.created` | inventory-service binding | |
| Queue | `inventory.product-created` | inventory-service | durable, dead-letter enabled |
| Dead-letter exchange | `erp.events.dlx` | inventory-service | topic, durable |
| Dead-letter queue | `inventory.product-created.dlq` | inventory-service | durable |

Each service declares only what it needs. Both declare the shared `erp.events` exchange with identical properties (`durable=true`, `autoDelete=false`), while inventory-service owns the consumer queue, its binding, and the dead-letter infrastructure.

## Prerequisites

- JDK 21
- MySQL 8+ running on `localhost:3306`
- Docker (for RabbitMQ)

## Database setup

```sql
CREATE DATABASE IF NOT EXISTS erp_product_db
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;

CREATE DATABASE IF NOT EXISTS erp_inventory_db
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

Tables are created by Hibernate (`spring.jpa.hibernate.ddl-auto=update`).

## Environment variables

Copy `.env.example` to `.env` for Docker Compose, and export the same values for the Java processes.

| Variable | Default | Used by |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/erp_product_db` / `.../erp_inventory_db` | services |
| `DB_USERNAME` | `root` | services |
| `DB_PASSWORD` | empty | services |
| `RABBITMQ_HOST` | `localhost` | services |
| `RABBITMQ_PORT` | `5672` | services |
| `RABBITMQ_USERNAME` | `erp` | services, compose |
| `RABBITMQ_PASSWORD` | `erp` | services, compose |

No production secret is committed. Set `DB_PASSWORD` and RabbitMQ credentials through the environment.

## Run RabbitMQ

```powershell
docker compose up -d rabbitmq
```

- AMQP: `localhost:5672`
- Management UI: <http://localhost:15672> (`erp` / `erp` by default)

## Run the services

Use JDK 21 and provide the database password.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.10'
$env:DB_PASSWORD = 'change-me'

cd inventory-service
.\mvnw.cmd spring-boot:run
```

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.10'
$env:DB_PASSWORD = 'change-me'

cd product-service
.\mvnw.cmd spring-boot:run
```

Start inventory-service at least once before creating products so it declares the durable queue and binding. After that, the queue preserves messages while the consumer is down and startup order no longer matters.

Existing services keep their current configuration:

```powershell
cd organization-service
.\mvnw.cmd spring-boot:run
```

```powershell
cd supplier-service
.\mvnw.cmd spring-boot:run
```

supplier-service validates organizations through `http://localhost:8081` when creating a supplier, so start organization-service first for that flow.

## REST API

### product-service (`8083`)

| Method | Path | Description |
|---|---|---|
| POST | `/api/products` | Create a product and publish `ProductCreatedEvent` |
| GET | `/api/products` | List products |
| GET | `/api/products/{id}` | Get a product |
| PUT | `/api/products/{id}` | Replace a product |
| DELETE | `/api/products/{id}` | Delete a product |

Create example:

```bash
curl -i -X POST http://localhost:8083/api/products \
  -H "Content-Type: application/json" \
  -d '{"name":"Laptop","sku":"SKU-001","description":"Business laptop","price":1499.99}'
```

`sku` is unique. Duplicate SKUs return `409`.

### inventory-service (`8084`)

| Method | Path | Description |
|---|---|---|
| GET | `/api/inventories/{id}` | Get inventory by id |
| GET | `/api/inventories/product/{productId}` | Get the inventory of a product |
| PATCH | `/api/inventories/{id}` | Update quantity |

```bash
curl -X PATCH http://localhost:8084/api/inventories/1 \
  -H "Content-Type: application/json" \
  -d '{"quantity":25}'
```

A product has at most one inventory record, enforced by a unique constraint on `product_id`.

## Reliability

- Exchange, queues and messages are durable/persistent.
- `product-service` stores each `ProductCreatedEvent` in `outbox_events` in the same transaction as the product. An after-commit application notification asynchronously wakes the publisher worker, while the scheduled worker remains the fallback. Both use the same atomic claim and publish logic, and mark rows `PUBLISHED` only after a positive publisher confirm with no returned/unroutable message.
- If RabbitMQ is unavailable, product creation still succeeds and the outbox row remains `PENDING` with the error and attempt count recorded. It is retried by a later notification or scheduled run, so the product is not lost and the event is not silently discarded.
- The consumer uses automatic acknowledgement, three retries (`1s`, `2x` backoff, capped at `5s`), and `default-requeue-rejected=false`; after retries are exhausted the message is routed to `inventory.product-created.dlq`. Failed messages are not discarded.
- Duplicate delivery is handled by checking `existsByProductId` and by the unique `product_id` constraint. A duplicate-key violation is logged with the `eventId` and acknowledged instead of retried.
- Malformed events throw `IllegalArgumentException`, are retried and then dead-lettered.
- If inventory-service is unavailable but its queue has already been declared, messages remain in `inventory.product-created` and are consumed when it reconnects.
- Outbox publishing is at-least-once. A publish that succeeds but whose `PUBLISHED` update fails is retried with the same `eventId`; consumers must remain idempotent.

## Transactional outbox

Product persistence and event publication are separate systems, so they cannot share a transaction. `product-service` now uses a transactional outbox:

- The product and its `ProductCreatedEvent` are written to the same local database in one transaction.
- After a successful commit, an application notification triggers an asynchronous worker run; the existing scheduled worker remains the fallback for lost notifications, crashes, and restarts.
- Both triggers call the same worker and use the same atomic claim, publisher confirms, and mandatory-return handling.
- A row is marked `PUBLISHED` only after a positive confirm and confirmation that the message was not returned as unroutable.
- Publishing failures leave the row `PENDING`, record the error, and increment the attempt count.

This removes the broker-availability coupling from product creation. It does not create cross-service atomicity, and it does not guarantee exactly-once delivery. A successful publish followed by a failure to update the outbox row produces a duplicate on retry; the stable `eventId` and the inventory-service idempotency handling make that safe. Application notifications are only wake-up signals; the database outbox remains the source of truth.

See [docs/transactional-outbox.md](docs/transactional-outbox.md) for the lifecycle, confirms, retries, and manual verification steps.

## Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.10'
$env:DB_PASSWORD = 'change-me'
cd product-service; .\mvnw.cmd test
cd ..\inventory-service; .\mvnw.cmd test
```

The tests use MySQL but do not require a running RabbitMQ broker. Most product tests disable the outbox worker with `app.outbox.enabled=false`; the hybrid notification tests enable it with a mocked publisher so they can verify the after-commit and fallback paths. Inventory integration tests disable the listener container with the `test` profile.

## Manual verification

1. Start RabbitMQ and open the management UI.
2. Start inventory-service first, then product-service.
3. `POST /api/products`.
4. `GET /api/inventories/product/{id}` returns `quantity: 0`.
5. In the UI, confirm the binding `erp.events → inventory.product-created` with routing key `product.created`.
6. Stop inventory-service, create another product, and confirm a message waits in `inventory.product-created`. Start inventory-service again and confirm the inventory row is created.
7. Inspect `inventory.product-created.dlq` for messages that exhausted retries.
8. With RabbitMQ running, create a product and confirm its outbox row becomes `PUBLISHED` immediately through the after-commit notification, without waiting for the polling interval.
9. Stop RabbitMQ, create a product, and confirm it returns `201` while its `outbox_events` row stays `PENDING`. Start RabbitMQ and confirm the scheduled fallback publishes the row within the configured interval and the inventory row appears.
10. If the inventory queue does not exist, the outbox row remains `PENDING` with an unroutable error instead of being discarded.

## Known limitations

- Outbox delivery is at-least-once; a publish can be retried after a successful send if marking it published fails.
- Published outbox rows are retained; there is no cleanup or archival job yet.
- Failed outbox rows are retried indefinitely at the fixed worker interval; there is no max-attempt or outbox dead-letter policy.
- After-commit notifications are in-memory and best-effort. A lost, delayed, or rejected notification is recovered by scheduled polling, not by retrying the notification.
- Multiple notifications can cause redundant pending-row scans; the atomic claim still prevents concurrent publication of the same row.
- If product-service publishes before inventory-service has ever declared its queue and binding, the message is returned as unroutable and the outbox row stays `PENDING` until the queue exists. Start inventory-service first or provision the topology separately.
- Product updates and deletions do not publish events, so inventory is not synchronized for them.
- One default warehouse and no stock reservation/deduction.
- DLQ messages require manual inspection or replay.
- The event contract is duplicated in both services because the repository has no shared module or parent POM.
