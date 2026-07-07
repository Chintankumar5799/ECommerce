# E-Commerce Production Readiness Audit & Bug Solutions Handbook (Detailed Reference Manual)

This document is a comprehensive compilation of all technical mistakes, security blockers, runtime errors, and completed/pending fixes mapped from the production readiness audit and the backend bug solutions log.

---

## Part 1: Production Readiness Audit Scorecard & Task Status

The application has been audited against standard production engineering pillars. The current status of resolved blockers and improvements is tracked below:

| Severity | Count | Status | Description |
|---|---|---|---|
| 🔴 **CRITICAL (Blockers)** | 5 / 5 | **100% COMPLETED** | High-risk items (secrets in git, wildcard CORS, public actuators, weak JWT keys) are fully resolved. |
| 🟠 **HIGH** | 12 / 12 | **100% COMPLETED** | Architecture violations (IDOR on checkout, direct repo injection, mixed DI, raw printing) are fully resolved. |
| 🟡 **MEDIUM** | ~30 | **90% COMPLETED** | Business logic bugs, pagination, caching, logging improvements are resolved. Docker DB setups & CI credentials cleanups are pending. |

---

## Part 2: Comprehensive Solutions Directory (1 - 38)

### 1. Localhost Database Socket Timeout (IPv6 vs IPv4)
*   **The Problem:** Java resolves `localhost` to the IPv6 loopback address (`::1`). Local databases bind exclusively to the IPv4 address (`127.0.0.1`). Because nothing listens on IPv6, connection requests hang until the socket timer runs out.
*   **The Solution:** Replace `localhost` with explicit `127.0.0.1` in all JDBC connection URLs.
    *   *Before:* `spring.datasource.postgres.url=jdbc:postgresql://localhost:5432/ecommerce`
    *   *After:* `spring.datasource.postgres.url=jdbc:postgresql://127.0.0.1:5432/ecommerce`

### 2. CORS Wide Open Vulnerability
*   **The Problem:** CORS configured with a wildcard `"*"` alongside `allowCredentials(true)` allows any malicious site to perform authenticated requests to the API on behalf of active users.
*   **The Solution:** Inject allowed origins from properties files and apply them as explicit origin patterns:
    *   *Properties:* `app.cors.allowed-origins=http://localhost:5173,http://localhost:3000`
    *   *SecurityConfig.java:*
        ```java
        @Value("${app.cors.allowed-origins}")
        private List<String> allowedOrigins;
        // ...
        configuration.setAllowedOriginPatterns(allowedOrigins);
        configuration.setAllowCredentials(true);
        ```

### 3. Hibernate ddl-auto Modes (Data Loss Risk)
*   **The Problem:** Using `create` or `create-drop` in production drops database tables and destroys data on startup. Using `update` is risky because implicit database modifications can cause deadlocks or corrupt tables.
*   **The Solution:** Set `spring.jpa.hibernate.ddl-auto=validate` in production, forcing the app to crash if the database schema disagrees with JPA entities, and use Flyway for versioned migrations.

### 4. IDOR Vulnerability in Business Controllers
*   **The Problem:** Sensitive endpoints like `/addToCart` accepted `userId` as request parameters, allowing users to manipulate other customers' data.
*   **The Solution:** Seal the `userId` as a custom claim inside the JWT token during authentication:
    ```java
    // AuthController on login/refresh
    String accessToken = jwtUtil.generateToken(userDetails, user.getId());
    ```
    And extract it in controllers via security context parameters:
    ```java
    @PostMapping("/addToCart")
    public ResponseEntity<?> addToCart(@AuthenticationPrincipal CustomUserPrincipal principal, ...) {
        Long userId = principal.getUserId(); // Extracted securely from memory!
    }
    ```

### 5. Configuration Injection Coupling
*   **The Problem:** Injecting a `@Configuration` class (e.g. `@Autowired private SecurityConfig config`) into controllers creates tight coupling and runs code out of order.
*   **The Solution:** Removed the configuration injection field entirely.

### 6. Dependency Injection Cleanups (Field vs Constructor)
*   **The Problem:** Mixing field-level `@Autowired` with constructor injection hides class dependencies and breaks unit test initialization.
*   **The Solution:** Enforced constructor-based injection for all components and declared fields as `private final`.

### 7. Strict Layered Architecture
*   **The Problem:** Controllers directly query database repositories (e.g., `userRepository.findByEmail`), violating layered decoupling.
*   **The Solution:** Refactored queries to route through the Service layer. Controllers only talk to Services.

### 8. Structured App Logging (No stdout/stderr)
*   **The Problem:** Using `System.out.println()` and `e.printStackTrace()` writes directly to terminal logs, bypassing logging frameworks (bypassing levels, file rollings, formats, and remote streaming).
*   **The Solution:** Replaced with SLF4J loggers:
    *   *Before:* `System.out.println("User is: " + user.getId());`
    *   *After:* `log.info("User logged in with ID: {}", user.getId());`

### 9. Stripe Payment Integration Exception Handling
*   **The Problem:** The `/pay` endpoint lacked exception handlers. If Stripe failed, raw `StripeException` stack traces leaked to clients, crashing the thread.
*   **The Solution:** Added validation checks and mapped library-specific exceptions to client responses:
    ```java
    try {
        // Stripe SDK calls...
    } catch (StripeException e) {
        log.error("Stripe payment failed: {}", e.getMessage());
        return ResponseEntity.status(502).body(Map.of("error", "Payment service unavailable: " + e.getMessage()));
    } catch (Exception e) {
        log.error("Unexpected checkout error: ", e);
        return ResponseEntity.status(500).body(Map.of("error", "Unexpected error occurred"));
    }
    ```

### 10. Returning JPA Entities Directly
*   **The Problem:** Returning database entity collections directly in controllers causes Jackson serialization loops, N+1 query loops on lazy collections, and caching errors.
*   **The Solution:** Map database entities to DTO responses before returning them:
    ```java
    List<Product> products = productRepository.findAll();
    List<ProductResponse> dtos = products.stream().map(p -> new ProductResponse(p.getName(), ...)).toList();
    return ResponseEntity.ok(dtos);
    ```

### 11. CartService.removeItem ID Mismatch
*   **The Problem:** `removeItem()` was calling `cartRepository.deleteById(userId)`, which deleted the cart row whose primary key equalled the user's ID, instead of deleting the correct cart item by variant ID.
*   **The Solution:** Created a derived query in the repository:
    ```java
    @Transactional
    void deleteByUserIdAndVariantVariantId(Long userId, Long variantId);
    ```

    **Advanced Tip:** Firing a Single SQL Query Directly
If you want to bypass the SELECT query and fire a single direct DELETE query to save database roundtrips, you can write a custom JPQL query in CartRepository.java using @Modifying like this:

java
@Modifying
@Query("DELETE FROM Cart c WHERE c.user.id = :userId AND c.variant.variantId = :variantId")
void deleteCartItemDirectly(@Param("userId") Long userId, @Param("variantId") Long variantId);
This will instantly execute just a single query to the database:

sql
DELETE FROM cart 
WHERE user_id = ? AND variant_id = ?;


### 12. Spring Data Derived Query Validation Mismatch
*   **The Problem:** Creating a derived repository query named `deleteByUserIdAndVariantId` caused startup failures because Spring Data attempted to resolve `Cart.variant.id` but the PK in `ProductVariants` was named `variantId`.
*   **The Solution:** Corrected the path suffix: `deleteByUserIdAndVariantVariantId`.

### 13. CartService.addToCart Duplicate Check Mismatch
*   **The Problem:** Adding the same item multiple times inserted duplicate records in the database instead of incrementing quantities.
*   **The Solution:** Query for existing cart entries first. If present, increment the quantity; otherwise, insert a new record.

### 14. E-Commerce Checkout Pricing & Discounting Mathematics
*   **The Problem:** The checkout calculations originally subtracted the discount from the subtotal twice, ignored item quantities, and had null safety bugs on promotional offer prices.
*   **The Solution:** Rewrote calculations:
    $$\text{Discount} = \sum (\text{Qty} \times \text{Original Price}) - \sum (\text{Qty} \times \text{Offer Price})$$
    $$\text{Tax} = 3\%, \quad \text{Shipping} = 1\%$$
    $$\text{Grand Total} = \sum (\text{Qty} \times \text{Offer Price}) + \text{Tax} + \text{Shipping}$$

### 15. Product Seller Foreign Key Constraints
*   **The Problem:** Product table records have a `@JoinColumn(nullable = false)` constraint pointing to `seller_id`, but product creation did not set the seller, throwing DB integrity errors.
*   **The Solution:** Extract the seller's ID from security context and bind the `User` object to the product before save.

### 16. Missing Pagination on High-Volume Queries
*   **The Problem:** Querying unpaginated arrays (e.g. `findAll()`) pulls entire database contents into Java heap memory, triggering OutOfMemory errors on large catalogs.
*   **The Solution:** Refactored endpoints to accept `Pageable` parameters and return `Page<DTO>` responses.

### 17. Security Risks: Committed Credentials
*   **The Problem:** Hardcoding AWS paths, passwords, and compromised `.pem` SSH key files inside `Jenkinsfile` or properties.
*   **The Solution:** Replaced hardcoded values with system environment variables and Jenkins credentials, storing SSH keys dynamically using `withCredentials()`.

### 18. Logger String Concatenation Performance
*   **The Problem:** Using `log.info("Message " + data)` allocates string memory even if the current logging level disables info prints.
*   **The Solution:** Use parameter brackets: `log.info("Message {}", data)`.

### 19. Logging Sensitive Customer Data
*   **The Problem:** Log prints wrote user passwords, authentication request bodies, and full JWT payloads to console logs at `INFO` levels.
*   **The Solution:** Changed logging statements to `log.debug()` or removed them.

### 20. Missing @Transactional(readOnly = true)
*   **The Problem:** Standard transactions take snapshots of all loaded entities for dirty-checking on commit, degrading read performance.
*   **The Solution:** Added `readOnly = true` to query methods to bypass dirty-checking logic.

### 21. Primitive Types for Entity Primary Keys
*   **The Problem:** Primitive primary keys (e.g., `private long id;`) default to `0` and prevent Hibernate from distinguishing new entities from updates.
*   **The Solution:** Declared PKs as object wrappers (`private Long id;`), which default to `null` and correctly trigger inserts.

### 22. Configuration Duplicate Beans
*   **The Problem:** Class structures marked as `@Component` were also manually declared as `@Bean` in configuration files, creating duplicate bean registrations.
*   **The Solution:** Removed duplicate configuration beans and let `@Component` component-scanning manage beans automatically.

### 23. Direct Long Fields instead of JPA Object Mapping
*   **The Problem:** Storing relations as raw fields (e.g. `private Long userId;` in `Order`) loses database referential integrity, creating orphaned rows.
*   **The Solution:** Mapped relations as `@ManyToOne` object associations with `@JoinColumn(name = "user_id")`.

### 24. Missing equals() and hashCode() on Entities
*   **The Problem:** Without custom equals/hashcodes, Java compares memory addresses rather than DB key identities, breaking set mappings.
*   **The Solution:** Auto-generated `equals()` and `hashCode()` inside entities comparing **only the `@Id` field** to prevent `StackOverflowError` recursions.

### 25. Security: Returning raw stack exception messages
*   **The Problem:** Global exception handlers returned `ex.getMessage()` to clients. This leaked database schemas, SQL syntax errors, and internal directories.
*   **The Solution:** Log the exception internally, but return a safe generic string: `"An unexpected error occurred. Please try again later."`.

### 26. REST API Versioning
*   **The Problem:** Modifying controller schemas broke older clients/integrations.
*   **The Solution:** Implemented versioned pathways at the controller/method level: `/api/v1/...`.

### 27. Swagger OpenAPI Configuration
*   **The Problem:** Lack of interactive documentation and dynamic testing support.
*   **The Solution:** Configured `springdoc-openapi-starter-webmvc-ui` and whitelisted `/swagger-ui/**` in Security filters.

### 28. API Rate Limiting
*   **The Problem:** Login/register endpoints were vulnerable to brute-force attacks and DDoS.
*   **The Solution:** Added `@RateLimiter(name = "authRateLimiter")` via Resilience4j to restrict requests to 5 per minute per client.

### 29. Caching Server Resilience
*   **The Problem:** If Redis went down, `@Cacheable` queries crashed and returned 500 error responses.
*   **The Solution:** Implemented `CachingConfigurer` registering a `CustomCacheErrorHandler` that swallows cache exceptions, letting queries fall back to databases.

### 30. Concurrent Deadlocks handling
*   **The Problem:** High-concurrency operations on product stock rows threw lock exceptions.
*   **The Solution:** Applied `@Retryable` to transaction entries, retrying up to 3 times with a 500ms delay:
    ```java
    @Retryable(retryFor = { CannotAcquireLockException.class }, maxAttempts = 3, backoff = @Backoff(delay = 500))
    ```

### 31. OAuth CSRF Security
*   **The Problem:** Completely disabling CSRF on OAuth2 redirection flows opened the system to login-CSRF hijacking attacks.
*   **The Solution:** Enabled `CookieCsrfTokenRepository.withHttpOnlyFalse()` but ignored REST stateful endpoints (`/api/**`).

### 32. Centralized Remote Log Streaming
*   **The Problem:** Log files stored locally are lost on container restart.
*   **The Solution:** Configured `LogstashTcpSocketAppender` in Logback to stream JSON logs to centralized Logstash TCP ports.

### 33. Hibernate Soft Delete Mismatches
*   **The Problem:** `@SQLDelete` and `@SQLRestriction` annotations used wrong table names and column names (`is_deleted` instead of the database column `deleted`).
*   **The Solution:** Corrected table names, target columns, and primary keys inside the annotations.

### 34. Distributed Tracing & MDC (Mapped Diagnostic Context)
*   **The Problem:** Jumbled logs in multi-threaded environments.
*   **The Solution:** Implemented [TraceFilter.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/TraceFilter.java) adding UUID `traceId` to SLF4J MDC, and updated [logback-spring.xml](file:///c:/E_Commerce/ecommerce-backend/src/main/resources/logback-spring.xml) log patterns.

### 35. Asynchronous Non-Blocking Tasks (Scenario 3)
*   **Status:** **PENDING**
*   **Problem:** Synchronous order notifications block checkout thread performance.
*   **Proposed Fix:** Create thread executors (`AsyncConfig.java`) and async service (`NotificationService.java`) with `@Async("taskExecutor")`.

### 36. Database Pessimistic Locking (Scenario 4)
*   **Status:** **COMPLETED**
*   **Problem:** Flash-sales trigger database optimistic version collisions.
*   **Solution:** Implemented `findByIdForUpdate` using `PESSIMISTIC_WRITE` locks in [ProductService.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/category/service/ProductService.java).

### 37. Event Streaming & Message Ordering in Kafka (Scenario 5)
*   **Status:** **PENDING**
*   **Problem:** Retries create duplicate events; partition splits corrupt order event sequence.
*   **Proposed Fix:** Enable `idempotence=true` and pass `orderId` as partition keys during publishing.

### 38. Head-of-Line Blocking in Consumers (Scenario 6)
*   **Status:** **PENDING**
*   **Problem:** Consumer retrying dead API connections blocks queue traffic.
*   **Proposed Fix:** Configure Spring `DefaultErrorHandler` forwarding failed messages to dead letter queues (`DLQ`).

---

## 📖 Deep-Dive Architectural Reference

### 39. Coupon vs. Voucher Business Logic Mappings
* **Coupons (Promo Codes):** Publicly shared codes (e.g. `SUMMER50`) allowing either percentage or fixed-amount subtractions from a shopping cart total. Usually reusable by multiple customers, subject to "once-per-customer" tracking tables.
* **Vouchers (Gift Cards / Store Credit):** Unique private codes (e.g. `VCH-9A3K`) representing explicit cash-equivalent value. They support single-use redemptions or a declining balance database model, acting as a secondary checkout payment method rather than a promotional discount.

### 40. Spring Bean Management: `@Configuration`/`@Bean` vs. `@Component`/`@Override`
* **Third-Party Bean Registration (`@Configuration` + `@Bean`):** Required when instantiating classes located inside external libraries (such as Stripe Client, Jackson ObjectMappers, or Swagger OpenAPI configurations). Since we cannot access their compiled source code to add class-level annotations, we write explicit factory methods returning these objects inside a configuration class.
* **Internal Customization (`@Component` + `@Override`):** Used when writing custom classes (such as `TraceFilter` or cache error handlers) that inherit from framework interfaces. We use `@Component` directly on our code for automatic scanning, and `@Override` to inject customized logic into Spring's request/response lifecycles.

### 41. Concurrency Management: Optimistic vs. Pessimistic Locking
* **Optimistic Locking (`@Version`):** Relies on checking database version columns on save. Recommended for low-concurrency systems. Under high-concurrency contention (like flash sales), it causes massive transaction rollbacks (`OptimisticLockException`), leading to a poor user experience.
* **Pessimistic Locking (`PESSIMISTIC_WRITE`):** Prevents collisions by immediately acquiring locks on read operations via the database engine (e.g., executing a `SELECT ... FOR UPDATE` statement). This forces concurrent requests to wait sequentially in a queue, preventing version collisions and ensuring successful processing without rollbacks.
