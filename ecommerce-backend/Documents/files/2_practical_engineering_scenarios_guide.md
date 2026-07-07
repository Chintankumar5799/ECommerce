# Practical Production Engineering Scenarios Guide (Thorough Reference)

This guide documents the complete practical engineering scenarios, including database optimizations, concurrency handling, async configurations, and event-driven architectures. 

---

## Part 1: Database Scenarios (1 - 9)

### Scenario 1: The 5 Million Row Challenge
*   **Status:** [COMPLETED]
*   **The Problem:** Under low row counts, database queries run instantly. When tables grow to millions of rows, poorly designed queries trigger sequential table scans, freezing application response times.
*   **Simulation:** Seeding `orders` with **5,000,000 records** using a Flyway script:
    ```sql
    INSERT INTO orders (id, user_id, total_amount, address, order_status, payment_method, payment_status, transaction_id)
    SELECT n, (1 + (random() * 10000)::int), (10 + (random() * 5000)::int),
           'Customer Address ' || n, 'PLACED', 'CARD', 'PAID', 'TXN' || n
    FROM generate_series(1, 5000000) AS n;
    ```
*   **Verification:** Verify row volume: `SELECT count(*) FROM orders;`.

### Scenario 2: Slow Query Index Optimization
*   **Status:** [PENDING]
*   **The Problem:** The query searches for orders matching an address keyword without an index:
    ```java
    @Query("SELECT o FROM Order o WHERE o.address LIKE %:keyword% ORDER BY o.totalAmount DESC")
    List<Order> findSlowReportByAddress(@Param("keyword") String keyword, Pageable pageable);
    ```
    This forces a Sequential Scan over 5 million rows, taking **5 to 10 seconds** per request.
*   **The Solution:** Create a new migration file `V2__add_index_to_orders.sql` adding a B-Tree index for sorting and a GiST/GIN Trigram index for wildcard text search:
    ```sql
    CREATE INDEX idx_orders_total_amount ON orders(total_amount DESC);
    CREATE EXTENSION IF NOT EXISTS pg_trgm;
    CREATE INDEX idx_orders_address_trgm ON orders USING gin (address gin_trgm_ops);
    ```
    *Result:* Query execution times drop to **under 50 milliseconds**.

### Scenario 3: Database Connection Loss & Resilience
*   **Status:** [COMPLETED]
*   **The Problem:** Database downtime or connection timeouts crash API calls with database failure exceptions.
*   **Simulation:** Configure connection timeout to 2 seconds (`spring.datasource.hikari.connection-timeout=2000`). Hit a database endpoint and immediately stop the database server.
*   **The Solution:** Configure **Resilience4j** retry interceptors to retry up to 3 times, waiting 2 seconds between attempts. If the database remains down, trigger a fallback method:
    ```java
    public ResponseEntity<?> slowReportFallback(Throwable t) {
        return ResponseEntity.status(503).body("The database is currently struggling or disconnected. Please try again later. (Resilience4j Fallback Activated)");
    }
    ```

### Scenario 4: The N+1 Query Problem (Hibernate's Silent Killer)
*   **Status:** [COMPLETED]
*   **The Problem:** Fetching a list of entities (e.g. Orders) with nested collections (e.g. OrderItems) fetches the list in 1 query, and then executes N extra queries to load the nested lists individually.
*   **Simulation:** Set `spring.jpa.show-sql=true` and call `/api/order/v1/orderHistory`. The logs show repeating `SELECT * FROM order_items WHERE order_id = ?` queries.
*   **The Solution:** Use `JOIN FETCH` inside the JPQL query to fetch the entities and their nested collections in a single unified SQL query:
    ```java
    @Query("SELECT o FROM Order o JOIN FETCH o.orderItems WHERE o.user.id = :userId")
    Page<Order> findByUserIdWithItems(@Param("userId") Long userId, Pageable pageable);
    ```

### Scenario 5: Offset Pagination vs. Keyset Pagination
*   **Status:** [COMPLETED]
*   **The Problem:** Offset pagination (`OFFSET 1000000 LIMIT 10`) forces the database to read, load, and discard the first 1,000,000 rows before returning the 10 target rows, causing high CPU load.
*   **The Solution:** Implement Keyset (Cursor) Pagination. Pass the last primary key value seen from the previous page:
    ```java
    @Query("SELECT o FROM Order o WHERE o.id < :lastOrderId ORDER BY o.id DESC LIMIT 10")
    List<Order> getNextPage(@Param("lastOrderId") Long lastOrderId);
    ```
    *Result:* Queries scale in O(log N) time regardless of depth.

### Scenario 6: Concurrency & Optimistic Locking
*   **Status:** [COMPLETED]
*   **The Problem:** Two threads read the same stock value (e.g., stock=1) and both decrement it simultaneously, resulting in overselling (stock=-1).
*   **The Solution:** Add an `@Version` property inside the entity:
    ```java
    @Version
    private Long version;
    ```
    Hibernate automatically executes updates matching the read version: `WHERE id = ? AND version = ?`. If another thread has updated the record, the version check fails, throwing an `OptimisticLockException` and preventing overselling.

### Scenario 7: Connection Pool Sizing
*   **Status:** [COMPLETED]
*   **The Problem:** Over-allocating connection pool capacity (e.g. setting size to 1,000) causes database CPU context-switching freezes.
*   **The Solution:** Apply the connection pool sizing formula:
    $$\text{Connections} = (\text{CPU Cores} \times 2) + \text{Effective Spindle Count}$$
    For a standard 4-core CPU server database, set connection pool sizes to approximately 10 to optimize sequential query throughput.

### Scenario 8: Database Overload & Read Replicas
*   **Status:** [COMPLETED]
*   **The Problem:** High query traffic overload degrades writing/transaction speeds.
*   **The Solution:** Set up Read Replicas in the cloud, routing all `@Transactional(readOnly = true)` query methods to read-only replica databases while transactional writes route to the master database.

### Scenario 9: Atomic Database Updates vs. Race Conditions
*   **Status:** [COMPLETED]
*   **The Problem:** Multithreaded requests adding to the same cart increment quantity in Java and save, causing write race conditions.
*   **The Solution:** Implement atomic modifying queries directly in the database repository:
    ```java
    @Modifying
    @Query("UPDATE Cart c SET c.quantity = c.quantity + :quantity WHERE c.user.id = :userId AND c.variant.variantId = :variantId")
    int incrementCartQuantity(@Param("userId") Long userId, @Param("variantId") Long variantId, @Param("quantity") int quantity);
    ```

---

## Part 2: Observability, Logging, & Concurrency Scenarios

### Scenario 10: Distributed Tracing via MDC (Mapped Diagnostic Context)
*   **Status:** [COMPLETED]
*   **The Problem:** Isolating logs for individual user requests in high-volume, multi-threaded production logs is impossible.
*   **The Solution:** Configure [TraceFilter.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/TraceFilter.java) to generate a UUID traceId and place it in MDC. In [logback-spring.xml](file:///c:/E_Commerce/ecommerce-backend/src/main/resources/logback-spring.xml), configure console and file layout formats:
    ```xml
    <property name="CONSOLE_LOG_PATTERN" value="%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - [%X{traceId}] - %msg%n" />
    ```

### Scenario 11: Logback JSON structured files
*   **Status:** [PENDING]
*   **The Problem:** Traditional text-based log files grow indefinitely and consume disk space. Additionally, logging tools (ELK, Datadog) cannot parse raw text easily.
*   **The Solution:** Add the Logstash encoder library and configure a Logback `RollingFileAppender` with a `LoggingEventCompositeJsonEncoder` daily rolling policy, archiving logs with `.gz` compression.

### Scenario 12: Async Non-Blocking Checkout Tasks
*   **Status:** [PENDING]
*   **The Problem:** Processing payments, checking inventory, and sending invoices/Slack alerts synchronously in the main web thread causes slow API times or checkouts to fail if email/Slack integrations are slow or down.
*   **The Solution:** Enable async execution using `@EnableAsync` and define a custom-tuned thread executor pool. Annotate notification methods with `@Async("taskExecutor")` so checkout returns immediately.

### Scenario 13: Concurrency & Database Pessimistic Locking
*   **Status:** [COMPLETED]
*   **The Problem:** Flash sales cause massive version mismatches and checkouts rollbacks under optimistic locking.
*   **The Solution:** Fetch the target variant using an exclusive lock (`SELECT ... FOR UPDATE`), check stock in Java, deduct quantity, and save:
    ```java
    // Repository
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM ProductVariants v WHERE v.id = :variantId")
    Optional<ProductVariants> findByIdForUpdate(@Param("variantId") Long variantId);
    
    // Service
    ProductVariants pv = repository.findByIdForUpdate(id).orElseThrow(...);
    if (pv.getQuantity() < qty) throw new InsufficientStockException();
    pv.setQuantity(pv.getQuantity() - qty);
    repository.save(pv);
    ```

---

## Part 3: Message Streaming Scenarios (Apache Kafka)

### Scenario 14: Kafka Message Duplication & Ordering
*   **Status:** [PENDING]
*   **The Problem:** Producer retries due to network failure write duplicate events. Also, out-of-order events (e.g. `OrderCancelledEvent` before `OrderCreatedEvent`) can occur if messages land in different partitions.
*   **The Solution:**
    1. Enforce idempotence in `application.properties`: `spring.kafka.producer.properties.enable.idempotence=true` and `acks=all`.
    2. Provide the `orderId` as the **partition key** during `kafkaTemplate.send()` so all events for the same order land in the same partition.

### Scenario 15: Head-of-Line Blocking in Consumers (DLQ)
*   **Status:** [PENDING]
*   **The Problem:** If a message fails to process (e.g. mail API fails), the consumer blocks the offset and keeps retrying, stalling all other orders and building up log lag.
*   **The Solution:** Configure a `DefaultErrorHandler` with a `DeadLetterPublishingRecoverer` (DLQ). If a message fails after 3 retries, route it to `<topic>.DLT` and move on to the next message.
