# System Architecture & Knowledge Base

This document consolidates the system architecture scorecard, development roadmaps, and advanced technical knowledge gathered from Java, Spring Boot, PostgreSQL, and Spring AI configurations.

---

## Part 1: System Scorecard & Recommended Roadmap

### System Scorecard (Current Status)

| Pillar | Rating | Focus |
| :--- | :--- | :--- |
| **Security** | **8.5 / 10** | **Strength:** JWT, Role-Based Access Control (RBAC), and BCrypt are implemented. CORS wildcard values are corrected. **Improvement:** Secure secrets rotation. |
| **Maintainability** | **7.5 / 10** | **Strength:** Clean separation of concerns (Controller -> Service -> Repository), constructor injection. **Improvement:** Unit testing coverage. |
| **Scalability** | **9.0 / 10** | **Strength:** Redis caching, async processing configurations, database index optimizations, and database pagination. **Improvement:** Read/Write replicas routing configuration. |
| **Failure Handling** | **9.5 / 10** | **Strength:** Resilience4j Circuit Breakers on external APIs; `@Retryable` handles database deadlocks. **Improvement:** Chaos Monkey testing. |
| **Observability** | **9.0 / 10** | **Strength:** Distributed Tracing (Trace IDs/MDC) and Spring Boot Actuator health endpoints are configured. **Improvement:** ELK/Logstash aggregation. |

### Recommended Development Roadmap
1.  **Immediate (Resilience):** Finalize the asynchronous thread pools (`AsyncConfig.java` and `NotificationService.java`) to offload non-blocking tasks.
2.  **Short-Term (Messaging):** Set up Apache Kafka. Implement the idempotent producer and partition key configurations for ordered event delivery.
3.  **Mid-Term (Infrastructure):** Dockerize the complete environment, configuring PostgreSQL and MariaDB databases in `docker-compose.yml`.

---

## Part 2: Java & Spring Boot Development Knowledge Base

### 1. Jackson Serialization with `JsonNode`
*   **The Mistake:** Mapped JSON columns (using `@JdbcTypeCode(SqlTypes.JSON)`) returned raw `JsonNode` fields directly to DTOs. This caused Jackson to serialize intermediate node metadata classes (e.g. `nodeType`, `array`, `object`) rather than clean JSON key-values.
*   **The Solution:** Convert the `JsonNode` string value into plain Java Collections (`Map` or `List`) using an `ObjectMapper`:
    ```java
    Object plainAttributes = new ObjectMapper().readValue(
        productVariants.getVariantAttributes().toString(),
        Object.class
    );
    ```

### 2. Hibernate `LazyInitializationException`
*   **The Mistake:** Accessing lazy-loaded collections (like `user.getRoles()`) outside the transaction scope (e.g., inside security filters after the transaction closed) threw session errors.
*   **The Solution:** Use `org.hibernate.Hibernate.initialize(user.getRoles())` inside `@Transactional` boundaries, or perform `JOIN FETCH` queries to load relations in one transaction block.

### 3. Lombok and MapStruct Processor Compilation Order
*   **The Mistake:** MapStruct mappers were failing to compile or failing to set values because Lombok getters/setters were not generated before MapStruct ran.
*   **The Solution:** Configure processor pathways inside `pom.xml`'s compiler plugin, forcing Lombok to compile *prior* to MapStruct:
    ```xml
    <annotationProcessorPaths>
        <path>
            <groupId>org.projectlombok</groupId>
            <artifactId>lombok</artifactId>
            <version>${lombok.version}</version>
        </path>
        <path>
            <groupId>org.mapstruct</groupId>
            <artifactId>mapstruct-processor</artifactId>
            <version>${mapstruct.version}</version>
        </path>
    </annotationProcessorPaths>
    ```

### 4. Cache Eviction Consistency
*   **The Mistake:** Saving or deleting products did not evict cached datasets, leaving clients with stale database reads.
*   **The Solution:** Annotate write and delete methods with `@CacheEvict(value = "products", allEntries = true)` to keep the query cache in sync.

### 5. Multi-DataSource Isolation (Spring AI vs Transaction DB)
*   **System Setup:**
    1.  PostgreSQL acts as the primary transaction database (`@Primary DataSource` and `@Transactional`).
    2.  MariaDB acts as the vector store database for AI embeddings.
    3.  To prevent conflicts, automatic autoconfiguration must be disabled (`@SpringBootApplication(exclude = { MariaDbStoreAutoConfiguration.class })`).
    4.  Manually build the `VectorStore` using a dedicated `JdbcTemplate` bound specifically to the MariaDB source.

---

## Part 3: Advanced Database & Infrastructure Checklist

### 1. Flyway Migrations vs. DDL Auto
*   Enforce `spring.jpa.hibernate.ddl-auto=validate` in both local and production configurations.
*   Never run `update` or `create-drop` in production to prevent metadata corruption. All schema updates must be managed via versioned migration files (`V1__schema.sql`) inside `db/migration`.

### 2. GIN Indexes & Partial Indexes (PostgreSQL)
*   **GIN Indexing:** Indexing keys/values nested in JSONB objects to speed up filtering on dynamic attributes:
    ```sql
    CREATE INDEX idx_variant_json ON product_variant USING gin (variant_attributes jsonb_path_ops);
    ```
*   **Partial Indexing:** Reduce search indexes space by indexing only subset conditions:
    ```sql
    CREATE INDEX idx_in_stock ON product_variant (variant_id) WHERE (quantity > 0);
    ```

### 3. Database stored procedures (PL/pgSQL)
*   To automate product variants generation on insert, write database-level stored procedures utilizing `jsonb_array_elements()` to minimize application-to-database roundtrips:
    ```sql
    CREATE PROCEDURE public.generate_variants(IN pid bigint) LANGUAGE plpgsql AS $$
    BEGIN
        INSERT INTO public.product_variant(product_id, variant_attributes, quantity)
        SELECT pid, v, 0 FROM jsonb_array_elements(
            (SELECT json_attributes FROM product WHERE id = pid)
        ) AS v;
    END; $$;
    ```
