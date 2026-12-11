# ERP Microservices

Spring Boot microservices for an ERP platform. Each service owns its database; services communicate over REST or RabbitMQ, never through shared tables or JPA relationships.

| Service | Port | Database | Communication |
|---|---|---|---|
| organization-service | 8081 | `erp_organization_db` | REST (consumed by supplier-service) |
| supplier-service | 8082 | `erp_supplier_db` | REST → organization-service |
| product-service | 8083 | `erp_product_db` | Publishes RabbitMQ events |
| inventory-service | 8084 | `erp_inventory_db` | Consumes RabbitMQ events |
| procurement-service | 8085 | `erp_procurement_db` | REST → organization-service, supplier-service, product-service; publishes RabbitMQ events |

Java 21 and Spring Boot 4.1.1 are used by every service.

## RabbitMQ event flows

### Product → Inventory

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

### Goods Receipt → Inventory

```
POST /api/goods-receipts
        │
        ▼
procurement-service ── validate receipt + update receivedQuantity
        │               save GoodsReceipt, items, and outbox event
        │               in one local transaction
        ▼
outbox worker ── after-commit notification + scheduled fallback
        │          publish stored event
        ▼
erp.events (topic exchange) ── routing key: goods-receipt.created
        │
        ▼
inventory.goods-receipt-created (durable queue)
        │
        ▼
inventory-service ── atomically increment inventory quantities
                      record eventId as processed in the same transaction
```

Each goods receipt creates one `GoodsReceiptCreatedEvent`. The payload contains only the quantities received by that receipt, so partial receipts are additive and independent. There is no shared Maven module, so the event class is defined independently in both services with the same JSON shape:

```json
{
  "eventId": "2b3c4d5e-6f70-4812-9abc-def012345678",
  "goodsReceiptId": 51,
  "purchaseOrderId": 17,
  "organizationId": 1,
  "eventType": "GOODS_RECEIPT_CREATED",
  "receivedAt": "2026-12-11T10:15:30Z",
  "items": [
    {"productId": 10, "receivedQuantity": 30}
  ]
}
```

## RabbitMQ topology

| Entity | Name | Declared by | Notes |
|---|---|---|---|
| Exchange | `erp.events` | product-service, procurement-service, inventory-service | topic, durable |
| Routing key | `product.created` | inventory-service binding | product created |
| Queue | `inventory.product-created` | inventory-service | durable, dead-letter enabled |
| Routing key | `goods-receipt.created` | inventory-service binding | goods receipt created |
| Queue | `inventory.goods-receipt-created` | inventory-service | durable, dead-letter enabled |
| Dead-letter exchange | `erp.events.dlx` | inventory-service | topic, durable |
| Dead-letter queue | `inventory.product-created.dlq` | inventory-service | durable |
| Dead-letter queue | `inventory.goods-receipt-created.dlq` | inventory-service | durable |

Each service declares only what it needs. Publishers declare the shared `erp.events` exchange with identical properties (`durable=true`, `autoDelete=false`), while inventory-service owns the consumer queues, bindings, and dead-letter infrastructure.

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

CREATE DATABASE IF NOT EXISTS erp_procurement_db
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

Tables are created by Hibernate (`spring.jpa.hibernate.ddl-auto=update`), including `outbox_events` in product-service and procurement-service and `processed_goods_receipt_events` in inventory-service.

Procurement order numbers are generated only when a purchase order is submitted, in the format `PO-YYYY-NNNNNN`. The `document_sequences` table is created by Hibernate on a fresh schema; manual MySQL upgrade scripts are in [`procurement-service/src/main/resources/db/migration`](procurement-service/src/main/resources/db/migration). Manual scripts for the procurement outbox and the inventory idempotency table are in the same `db/migration` folders (no migration runner is configured).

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
- `procurement-service` stores each `GoodsReceiptCreatedEvent` in its own `outbox_events` in the same local transaction that saves the goods receipt, receipt items, `PurchaseOrderItem.receivedQuantity` changes, and status changes. The same after-commit notification plus scheduled fallback publishes it.
- The consumer uses automatic acknowledgement, three retries (`1s`, `2x` backoff, capped at `5s`), and `default-requeue-rejected=false`; after retries are exhausted the message is routed to the matching inbound queue's DLQ. Failed messages are not discarded.
- Product creation idempotency is handled by checking `existsByProductId` and by the unique `product_id` constraint. A duplicate-key violation is logged with the `eventId` and acknowledged instead of retried.
- Goods receipt idempotency is enforced in the database by `processed_goods_receipt_events.event_id`. The marker is inserted with `INSERT IGNORE` in the same transaction as the inventory update. A duplicate delivery inserts zero rows and returns without changing stock; if inventory processing fails, the transaction rolls back both the marker and the quantity change so RabbitMQ can retry safely.
- Malformed events throw `IllegalArgumentException`, are retried and then dead-lettered.
- If inventory-service is unavailable but its queues have already been declared, messages remain in the queues and are consumed when it reconnects.
- Inventory increments use a pessimistic row lock (`SELECT ... FOR UPDATE`) on the inventory row. Concurrent goods receipt events therefore serialize per product and cannot lose quantity updates.
- Outbox publishing is at-least-once. A publish that succeeds but whose `PUBLISHED` update fails is retried with the same `eventId`; consumers must remain idempotent.

## Transactional outbox

Local persistence and event publication are separate systems, so they cannot share a transaction. `product-service` uses a transactional outbox for `ProductCreatedEvent`, and `procurement-service` uses the same pattern for `GoodsReceiptCreatedEvent`:

- The aggregate and its event are written to the same local database in one transaction.
- After a successful commit, an application notification triggers an asynchronous worker run; the scheduled worker remains the fallback for lost notifications, crashes, and restarts.
- Both triggers call the same worker and use the same atomic claim, publisher confirms, and mandatory-return handling.
- A row is marked `PUBLISHED` only after a positive confirm and confirmation that the message was not returned as unroutable.
- Publishing failures leave the row `PENDING`, record the error, and increment the attempt count.

This removes broker-availability coupling from aggregate creation. It does not create cross-service atomicity, and it does not guarantee exactly-once delivery. A successful publish followed by a failure to update the outbox row produces a duplicate on retry; the stable `eventId` and the inventory-service idempotency handling make that safe. Application notifications are only wake-up signals; the database outbox remains the source of truth.

See [docs/transactional-outbox.md](docs/transactional-outbox.md) for the lifecycle, confirms, retries, and manual verification steps.

## Tests

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.10'
cd product-service; .\mvnw.cmd test
cd ..\inventory-service; .\mvnw.cmd test
cd ..\procurement-service; .\mvnw.cmd test
```

Product-service tests use the configured MySQL database. Inventory-service and procurement-service tests use H2 in MySQL mode through the `test` profile and do not require MySQL or a running RabbitMQ broker. Most product and procurement tests disable the outbox worker with `app.outbox.enabled=false`; the hybrid notification tests enable it with a mocked publisher so they can verify the after-commit and fallback paths. Inventory integration tests disable the listener container with the `test` profile.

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
11. Create and approve a purchase order, then `POST /api/goods-receipts` for part of the ordered quantity. Confirm `inventory.goods-receipt-created` receives one message and the product's inventory quantity increases by exactly the received quantity.
12. Create a second receipt for the remaining quantity. Confirm a second, separate event is published and the inventory increases again by that receipt's quantity.
13. Confirm `procurement-service.outbox_events` contains one row per goods receipt and `inventory-service.processed_goods_receipt_events` contains the matching `eventId` values.
14. Re-deliver a goods receipt message from the RabbitMQ UI. Confirm the inventory quantity does not change and no second processed-event row is created.

## Known limitations

- The existing inventory model identifies a stock record by `product_id` only. It has no `organization_id` or `warehouse_id`, and neither Purchase Order nor Goods Receipt currently carries a warehouse. `GoodsReceiptCreatedEvent.organizationId` is therefore not used for the inventory lookup. Supporting multiple organizations or warehouses requires schema, API, and product/inventory event changes; this integration does not invent a default warehouse.
- `processed_goods_receipt_events` rows are retained; there is no cleanup or archival job yet.
- Outbox delivery is at-least-once; a publish can be retried after a successful send if marking it published fails.
- Published outbox rows are retained; there is no cleanup or archival job yet.
- Failed outbox rows are retried indefinitely at the fixed worker interval; there is no max-attempt or outbox dead-letter policy.
- After-commit notifications are in-memory and best-effort. A lost, delayed, or rejected notification is recovered by scheduled polling, not by retrying the notification.
- Multiple notifications can cause redundant pending-row scans; the atomic claim still prevents concurrent publication of the same row.
- If product-service publishes before inventory-service has ever declared its queue and binding, the message is returned as unroutable and the outbox row stays `PENDING` until the queue exists. Start inventory-service first or provision the topology separately.
- Product updates and deletions do not publish events, so inventory is not synchronized for them.
- Inventory supports quantity only; there is no stock reservation, deduction, or warehouse-level stock model.
- DLQ messages require manual inspection or replay.
- Event contracts are duplicated in producer and consumer because the repository has no shared module or parent POM.
