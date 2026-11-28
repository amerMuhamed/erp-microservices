# Transactional Outbox in product-service

This document describes the transactional outbox implementation used by `product-service` to publish `ProductCreatedEvent` reliably without making product creation depend on RabbitMQ availability.

## 1. The problem with the original implementation

Originally, `ProductServiceImpl.create()` saved the product and immediately published the event:

```java
Product saved = productRepository.save(product);
productEventPublisher.publishProductCreated(saved.getId());
```

`publishProductCreated` called `RabbitTemplate.convertAndSend(...)`. This had two problems:

- **Availability coupling:** if RabbitMQ was unavailable, the publish threw and the product transaction rolled back. A broker outage prevented product creation.
- **Atomicity illusion:** even when RabbitMQ was available, the database commit and the broker publish were still two separate operations. A crash or connection failure between them could produce a product without an event, or an event for a product that was never committed.

Returning from `convertAndSend()` only means the client handed bytes to the connection. It does not prove that the broker accepted the message or routed it to a queue.

## 2. How the Outbox Pattern solves it

`product-service` now writes an `outbox_events` row in the same database transaction as the product:

```java
@Transactional
public ProductResponse create(ProductRequest request) {
    // validate + save product
    Product saved = productRepository.save(product);

    ProductCreatedEvent event = ProductCreatedEvent.of(saved.getId());
    String payload = jsonMapper.writeValueAsString(event);
    outboxEventRepository.save(new OutboxEvent(
            event.eventId().toString(),
            event.eventType(),
            event.productId(),
            payload
    ));

    return ProductResponse.from(saved);
}
```

The product and the event are committed or rolled back together. Product creation no longer opens a RabbitMQ connection.

A separate `OutboxPublisherWorker` reads committed pending rows and publishes them. The broker is therefore eventually consistent with the product database, and a broker outage only delays delivery.

This is a local transaction only. It does not create a distributed transaction between MySQL and RabbitMQ.

## 3. Complete event lifecycle

```
POST /api/products
        |
        v
BEGIN
  insert product
  serialize ProductCreatedEvent
  insert outbox_events (status = PENDING, attempts = 0)
COMMIT
        |
        v
OutboxPublisherWorker (every app.outbox.publish-interval-ms)
        |
        v
claim row: status = PENDING and lease expired
  update locked_until = now + lease, attempts = attempts + 1
COMMIT
        |
        v
RabbitTemplate.send(erp.events, product.created, stored JSON, CorrelationData(eventId))
        |
        v
wait for the correlated publisher confirm (bounded)
        |
        +-- ack and no return --> status = PUBLISHED, published_at = now
        |
        +-- nack / returned / timeout / exception
                --> last_error = reason, locked_until = NULL, status stays PENDING
```

The worker never changes the event ID. Each retry publishes the same `eventId`, the same JSON payload, and uses the same correlation ID.

## 4. How retries work

- The worker runs on a fixed delay (`app.outbox.publish-interval-ms`, default `5000` ms).
- Each run fetches at most `app.outbox.batch-size` rows (default `50`) whose status is `PENDING` and whose lease has expired.
- A row is claimed with an atomic update. The update increments `attempts` and sets `locked_until`; a second worker cannot claim the same row while the lease is valid.
- The claim transaction commits before any RabbitMQ operation. The network wait happens with no database transaction open.
- On success, the row becomes `PUBLISHED` and `published_at` is set.
- On failure, `last_error` is recorded, `locked_until` is cleared, and the row remains `PENDING`. The next scheduled run tries again.
- `attempts` is incremented when the row is claimed, so a crash during publishing is still recorded as an attempt.
- The lease (`app.outbox.claim-lease-ms`, default `30000` ms) also recovers rows left behind by a crashed worker or application instance.

There is currently no maximum attempt count, backoff schedule, or dead-letter queue for outbox rows. A persistent error is retried on every interval until an operator fixes it.

## 5. What happens when RabbitMQ is unavailable

Product creation still commits:

1. The product row is inserted.
2. The outbox row is inserted as `PENDING`.
3. The HTTP request returns `201 Created`.

The worker's publish then fails with a connection exception, or the confirmation never arrives. The row stays `PENDING` with the error recorded and is retried later. When RabbitMQ becomes available, a subsequent run publishes the stored payload and marks the row `PUBLISHED`.

If the RabbitMQ exchange exists but no queue is bound to `product.created`, the broker returns the mandatory message. The worker treats the return as a failure, so the event stays `PENDING` and is retried. It is not silently discarded.

## 6. Why duplicate publishing is still possible

The outbox guarantees **at-least-once** delivery, not exactly-once:

- The broker can accept and route a message, then the application can fail or lose its database connection before `markPublished` commits.
- The lease can expire while a slow publish is still in flight, allowing another worker to retry the row.
- A publisher confirmation can time out even though the broker eventually accepted the message.

In all of these cases the event is retried with the same `eventId`. `inventory-service` already tolerates duplicates with `existsByProductId` and the unique `product_id` constraint. No new idempotency mechanism was added there.

## 7. How publisher confirms work

`product-service` configures:

```properties
spring.rabbitmq.publisher-confirm-type=correlated
spring.rabbitmq.publisher-returns=true
spring.rabbitmq.template.mandatory=true
```

For each publication the worker creates a `CorrelationData` whose ID is the stored `eventId`. Spring AMQP completes `correlationData.getFuture()` when the broker sends the corresponding ack or nack.

The worker marks the event `PUBLISHED` only when all of the following are true:

1. The future completed within `app.outbox.confirm-timeout-ms` (default `5000` ms).
2. The confirm is an ack.
3. `correlationData.getReturned()` is `null`, meaning the mandatory message was routable.

Because `publisher-returns` and `mandatory` are enabled, an unroutable message produces a return. The return is populated before the correlated future completes, so the worker can detect it reliably. A return is not a nack: the broker still acks the publish, but the message did not reach a queue. That is why the return check is separate from the ack check.

A negative confirm, a timeout, a connection failure, a returned message, or an exception all leave the row `PENDING`.

## 8. Manual testing

Prerequisites: MySQL, RabbitMQ, inventory-service, and product-service running.

1. Confirm the topology exists in the RabbitMQ management UI:

   ```text
   erp.events -> inventory.product-created (routing key: product.created)
   ```

2. Stop RabbitMQ:

   ```powershell
   docker compose stop rabbitmq
   ```

3. Create a product:

   ```powershell
   curl -X POST http://localhost:8083/api/products `
     -H "Content-Type: application/json" `
     -d '{"name":"Outbox test","sku":"OUTBOX-1","price":10.00}'
   ```

   The request should return `201 Created`.

4. Inspect the outbox row:

   ```sql
   SELECT id, event_id, event_type, aggregate_id, status, attempts, last_error,
          created_at, published_at, locked_until
   FROM erp_product_db.outbox_events
   WHERE aggregate_id = <product id>;
   ```

   Expected: `status = PENDING`, `attempts` increasing every few seconds, `last_error` containing a connection error, `published_at = NULL`.

5. Confirm that no inventory row exists yet:

   ```text
   GET http://localhost:8084/api/inventories/product/<product id>
   ```

   Expected: `404 Not Found`.

6. Start RabbitMQ:

   ```powershell
   docker compose start rabbitmq
   ```

   Wait for the next worker interval (default 5 seconds). Re-run the outbox query.

   Expected: `status = PUBLISHED`, `published_at` set, `last_error = NULL`.

7. Confirm inventory initialization:

   ```text
   GET http://localhost:8084/api/inventories/product/<product id>
   ```

   Expected: `quantity: 0`.

8. To test an unroutable message, stop inventory-service, delete the `inventory.product-created` queue in the management UI, and create another product. The outbox row must remain `PENDING`, and `last_error` must mention an unroutable message. Declare the queue again by starting inventory-service; the next worker run publishes it.

## 9. Configuration reference

| Property | Default | Meaning |
|---|---|---|
| `app.outbox.enabled` | `true` | Creates and schedules the publisher worker |
| `app.outbox.publish-interval-ms` | `5000` | Fixed delay between worker runs |
| `app.outbox.batch-size` | `50` | Maximum rows fetched per run |
| `app.outbox.confirm-timeout-ms` | `5000` | Maximum wait for a publisher confirm |
| `app.outbox.claim-lease-ms` | `30000` | Claim lease before another worker may retry |

Disable the worker in tests or during maintenance:

```properties
app.outbox.enabled=false
```

## 10. Remaining limitations

- At-least-once delivery: duplicate events are possible; the consumer remains idempotent.
- Published rows are retained. There is no cleanup, archival, or retention job yet.
- Failed rows are retried indefinitely with fixed spacing; there is no max-attempt policy or dead-letter mechanism.
- Product updates and deletions still do not emit events.
- The outbox stores the event payload. If the event schema changes, consumers must handle both old and new stored payloads.
- No cross-service transaction exists; inventory remains eventually consistent.
