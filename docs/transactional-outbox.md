# Transactional Outbox in product-service

This document describes the transactional outbox implementation used by `product-service` to publish `ProductCreatedEvent` reliably without making product creation depend on RabbitMQ availability. `procurement-service` uses the same pattern in its own database to publish `GoodsReceiptCreatedEvent` after a goods receipt commits.

The implementation uses a **hybrid delivery model**: an after-commit application notification wakes an asynchronous worker immediately, while the existing scheduled worker remains the fallback that recovers anything the notification misses. MySQL remains the source of truth in both paths.

## Hybrid delivery: notification plus polling

There are two triggers for the same publishing logic:

1. **Normal path:** when a product transaction commits, `ProductServiceImpl` has already published an `OutboxEventCommittedEvent` inside that transaction. A `@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)` listener receives the event only after a successful commit and asks an `@Async` trigger to run `OutboxPublisherWorker.publishPendingEvents()` immediately.
2. **Fallback path:** the existing `@Scheduled` worker continues to run every `app.outbox.publish-interval-ms` and processes any rows still `PENDING`.

The notification is only a wake-up signal. It is not durable and does not carry the authoritative event data. The worker always reloads pending rows from MySQL, claims them atomically, and publishes the stored payload.

### Why hybrid?

Polling alone adds latency up to the polling interval. Notifications alone are unsafe because an in-memory notification can be lost when the application crashes, restarts, or rejects a task. Combining them gives low normal latency without giving up the outbox's recovery guarantee.

| | After-commit notification | Scheduled polling |
|---|---|---|
| Trigger | successful database commit | fixed timer |
| Typical latency | immediate | up to `app.outbox.publish-interval-ms` |
| Durability | none; in-memory only | database-driven |
| Role | fast path | guaranteed fallback |
| If it fails | row remains `PENDING` | retries the row later |

### Complete hybrid flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant P as ProductService
    participant DB as MySQL outbox
    participant EP as ApplicationEventPublisher
    participant L as OutboxEventNotificationListener
    participant A as OutboxProcessingTrigger
    participant W as OutboxPublisherWorker
    participant R as RabbitMQ

    C->>P: POST /api/products
    P->>DB: BEGIN; insert product + PENDING outbox row
    P->>EP: publish OutboxEventCommittedEvent
    P->>DB: COMMIT
    Note over EP,L: listener runs only after a successful commit
    EP-->>L: OutboxEventCommittedEvent
    L->>A: trigger(eventId)
    A->>W: publishPendingEvents() asynchronously
    W->>DB: find pending rows + atomic claim
    W->>R: publish stored payload
    R-->>W: ack / nack / returned message
    W->>DB: mark PUBLISHED or keep PENDING

    loop fallback every app.outbox.publish-interval-ms
        W->>DB: find pending rows + atomic claim
        W->>R: publish stored payload
        R-->>W: ack / nack / returned message
        W->>DB: mark PUBLISHED or keep PENDING
    end
```

### Transaction boundaries

- The product row and the outbox row are written in one local transaction.
- The application event is published inside that transaction, but the listener is registered for `AFTER_COMMIT`. A rollback does not invoke it.
- The listener only schedules work. The `@Async` trigger and the RabbitMQ publish run after the transaction has completed.
- The worker claims a row in its own short transaction, commits, and then performs the network call. No database transaction is held while waiting for a publisher confirm.
- If the asynchronous executor rejects a task, the listener logs the failure instead of propagating it into the already-committed request. The row stays `PENDING` for polling.

### Crash and failure behavior

- **Crash after commit, before the listener:** the outbox row is already committed. Scheduled polling finds it later.
- **Notification lost or rejected:** the row remains `PENDING`; scheduled polling recovers it.
- **Crash during publishing:** the claim lease expires and a later trigger can claim the row again.
- **Broker accepts the message but the `PUBLISHED` update fails:** the row is retried with the same `eventId`, so delivery remains at-least-once.
- **RabbitMQ unavailable:** both triggers leave the row `PENDING` with the error and increment the attempt count.

### Why the database remains the source of truth

The notification contains only an `eventId` for diagnostics. It never replaces the outbox row and is never used as the payload source. If the notification is duplicated, delayed, or lost, the worker still reads the committed row. If the application restarts, the in-memory notification is gone but the row is not.

### Concurrency and the claim

Both triggers call the same `publishPendingEvents()` method. They may fetch the same batch concurrently, but the claim is a conditional update:

```sql
UPDATE outbox_events
SET locked_until = :lease, attempts = attempts + 1
WHERE id = :id
  AND status = 'PENDING'
  AND (locked_until IS NULL OR locked_until < :now)
```

Only one update changes a row. The other trigger skips it, so the same event is not published concurrently under normal claim conditions. The batch size and lease configuration are unchanged.

### Limitations of in-memory notifications

- They are best-effort and do not survive an application restart.
- They are local to one application instance; another instance relies on polling.
- They provide no ordering guarantee; the worker still processes rows in database order within a batch.
- Multiple product creations can enqueue multiple asynchronous runs. They are safe because of the claim, but they can cause redundant pending-row queries.
- The bounded executor can reject work under load; rejection is logged and polling recovers the event.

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
    OutboxEvent outboxEvent = outboxEventRepository.save(new OutboxEvent(
            event.eventId().toString(),
            event.eventType(),
            event.productId(),
            payload
    ));
    applicationEventPublisher.publishEvent(
            new OutboxEventCommittedEvent(outboxEvent.getEventId())
    );

    return ProductResponse.from(saved);
}
```

The product and the event are committed or rolled back together. Product creation no longer opens a RabbitMQ connection. The application event is also part of the transaction, but its listener only runs after commit.

A separate `OutboxPublisherWorker` reads committed pending rows and publishes them. It can be started by the after-commit notification or by the scheduled fallback. The broker is therefore eventually consistent with the product database, and a broker outage only delays delivery.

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
  publish OutboxEventCommittedEvent
COMMIT
        |
        +------------------------------+
        |                              |
        v                              v
AFTER_COMMIT notification       @Scheduled fallback
  -> @Async trigger               (every app.outbox.publish-interval-ms)
        |                              |
        +--------------+---------------+
                       |
                       v
        OutboxPublisherWorker.publishPendingEvents()
                       |
                       v
        claim row: status = PENDING and lease expired
          update locked_until = now + lease, attempts = attempts + 1
        COMMIT
                       |
                       v
        RabbitTemplate.send(erp.events, product.created,
                            stored JSON, CorrelationData(eventId))
                       |
                       v
        wait for the correlated publisher confirm (bounded)
                       |
                       +-- ack and no return --> status = PUBLISHED, published_at = now
                       |
                       +-- nack / returned / timeout / exception
                               --> last_error = reason, locked_until = NULL,
                                   status stays PENDING
```

The worker never changes the event ID. Each retry publishes the same `eventId`, the same JSON payload, and uses the same correlation ID. The notification path and the scheduled path both execute the same worker method.

## 4. How retries work

- The worker can be started immediately by the after-commit notification or by the scheduled fallback (`app.outbox.publish-interval-ms`, default `5000` ms).
- Each run fetches at most `app.outbox.batch-size` rows (default `50`) whose status is `PENDING` and whose lease has expired.
- A row is claimed with an atomic update. The update increments `attempts` and sets `locked_until`; a second trigger cannot claim the same row while the lease is valid.
- The claim transaction commits before any RabbitMQ operation. The network wait happens with no database transaction open.
- On success, the row becomes `PUBLISHED` and `published_at` is set.
- On failure, `last_error` is recorded, `locked_until` is cleared, and the row remains `PENDING`. The next notification or scheduled run tries again.
- `attempts` is incremented when the row is claimed, so a crash during publishing is still recorded as an attempt.
- The lease (`app.outbox.claim-lease-ms`, default `30000` ms) also recovers rows left behind by a crashed worker or application instance.
- The notification path normally publishes within milliseconds. The scheduled interval bounds the recovery latency when the notification is missed.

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

   The request should return `201 Created`. The after-commit notification attempts an immediate publish; because RabbitMQ is stopped, that attempt records a failure and leaves the row `PENDING`.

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

   The notification is not retried, so wait for the next scheduled worker interval (default 5 seconds). Re-run the outbox query.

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
| `app.outbox.enabled` | `true` | Creates the worker, notification listener, async trigger, and scheduled fallback |
| `app.outbox.publish-interval-ms` | `5000` | Fallback fixed delay between worker runs |
| `app.outbox.batch-size` | `50` | Maximum rows fetched per run |
| `app.outbox.confirm-timeout-ms` | `5000` | Maximum wait for a publisher confirm |
| `app.outbox.claim-lease-ms` | `30000` | Claim lease before another worker may retry |

The asynchronous notification executor is a `ThreadPoolTaskExecutor` named `outboxTaskExecutor` with core size `1`, maximum size `2`, and queue capacity `100`. It is intentionally separate from the scheduler and is not exposed as a new configuration property in this change.

Disable the hybrid worker in tests or during maintenance:

```properties
app.outbox.enabled=false
```

With the worker disabled, product creation still writes the outbox row, but neither the notification path nor the scheduled fallback publishes it.

## 10. Remaining limitations

- At-least-once delivery: duplicate events are possible; the consumer remains idempotent.
- Published rows are retained. There is no cleanup, archival, or retention job yet.
- Failed rows are retried indefinitely with fixed spacing; there is no max-attempt policy or dead-letter mechanism.
- Application notifications are in-memory and best-effort. A lost, delayed, or rejected notification is recovered by scheduled polling, not by retrying the notification itself.
- Multiple notifications can cause redundant pending-row scans. The atomic claim prevents concurrent publication of the same row, but it does not deduplicate the scans.
- The bounded asynchronous executor can reject work under load. Rejection is logged and the scheduled fallback remains responsible for the row.
- Product updates and deletions still do not emit events.
- The outbox stores the event payload. If the event schema changes, consumers must handle both old and new stored payloads.
- No cross-service transaction exists; inventory remains eventually consistent.
