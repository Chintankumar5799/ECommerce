# Spring AI Production Readiness & Bug Solutions Log

This document tracks all solved AI engineering issues, architectural decisions, and configurations for the Spring AI backend. Use it as a quick reference handbook.

---

## 📂 Solved AI Engineering Scenarios

### 1. Chat Memory Storage (RAM vs Database)
*   **The Issue:** The application threw `SQLSyntaxErrorException: Table 'springai.SPRING_AI_CHAT_MEMORY' doesn't exist` and crashed the API thread.
*   **The Root Cause:** In `AIConfig.java`, `JdbcChatMemoryRepository` was requested. Spring Boot tried to load the chat history from a database table that was not initialized in the MariaDB database.
*   **The Solution:** Swapped to `InMemoryChatMemoryRepository` by injecting the generic `ChatMemory` bean.
*   **When to use which:**
    *   **`InMemoryChatMemoryRepository`:** Use for local testing, development, and low-traffic systems. It saves history in RAM. It takes 0ms but is cleared when the server restarts.
    *   **`JdbcChatMemoryRepository` (or Redis):** Use for production. It persists chat history across server restarts, but requires the database tables to be created first.

---

### 2. Strict Database UUID Constraints on Vector IDs
*   **The Issue:** Database threw `Incorrect uuid value: 'variant_35' for column 'id'`.
*   **The Root Cause:** The MariaDB `vector_store` table defines the `id` column as a strict `UUID` type. Passing a plain string (like `'variant_35'`) caused a database syntax rejection.
*   **The Solution:** Used Java's **`java.util.UUID.nameUUIDFromBytes(sourceString.getBytes())`** to generate a deterministic UUID.
*   **Why it works:** It always generates the *exact same UUID* for the same input string. This satisfies the database's `UUID` type constraint while keeping the ingestion **idempotent** (so it performs an `UPSERT` and updates existing entries instead of creating duplicates).

---

### 3. Dynamic Category Metadata Extraction
*   **The Issue:** Hardcoded property checks (e.g. `if (attributes.containsKey("color"))`) made the AI ingestion rigid, breaking when new product categories (like furniture or electronics) were added.
*   **The Root Cause:** Manually mapping fields fails in scaling catalogs with dynamic attributes.
*   **The Solution:** Iterated dynamically over Jackson's `JsonNode` fields using `attributes.fields()`.
*   **Why it works:** It takes every key-value pair inside the dynamic JSONB map and copies it into the Spring AI Document metadata dynamically, supporting any category out-of-the-box.

### 4. General-Purpose DTO for AI Responses
*   **The Goal:** Return structured JSON objects from the LLM that work for *any* product category (ACs, Clothing, Furniture) instead of hardcoding category-specific fields (like `color` or `fit`).
*   **The Issue:** Hardcoding fields in a DTO (e.g., `StylistPrescription`) breaks the AI when a user asks for non-fashion items (like room dimensions for an Air Conditioner).
*   **The Solution:** Created a `RecommendationPrescription` DTO with a dynamic `Map<String, String> searchCriteria`. We then used Spring AI's `BeanOutputConverter` to enforce this JSON schema onto the LLM prompt.
*   **Why it works:** The LLM can dynamically output `{"tonnage": "1.5"}` for ACs, or `{"color": "Blue"}` for shirts. The system parses it into a generic Java Map, which can then be used to filter the Vector Database without breaking.

### 5. Enterprise RAG Architecture (Why AI Returns JSON, not Answers)
*   **The Issue:** If the LLM generates a conversational response directly from a user's prompt (e.g., "Recommend an AC"), it often hallucinates fake products that do not exist in the store's inventory.
*   **The Solution (3-Phase RAG):** 
    1. **Intent Parser:** The LLM translates the user's messy question into a strict JSON object (`RecommendationPrescription`) containing search criteria.
    2. **Vector Search:** The backend takes this JSON and searches the Postgres/MariaDB vector store for *actual* matching products.
    3. **Final Generation:** The retrieved database products are fed *back* into the LLM, which then generates a safe, conversational answer based strictly on real inventory.
*   **Why it works:** By forcing a structured JSON output first, we guarantee the AI acts as a search translator rather than a hallucinating conversationalist.

---

## 🔮 Future AI Log & Notes
*(Use this section to document future AI integrations, model upgrades, and troubleshooting steps as the system evolves).*

### 6. Custom Input Sanitization & Jailbreak Prevention (SecurityGuardAdvisor)
*   **The Issue:** User queries containing malicious inputs (jailbreaks like "ignore previous instructions", hacking terms, admin credentials attempts) can bypass LLM system instructions and manipulate model outputs.
*   **The Solution:** Implemented a custom `SecurityGuardAdvisor` that implements Spring AI's `CallAdvisor` and `StreamAdvisor` interfaces to intercept both blocking and streaming AI calls before sending them to the LLM.
*   **Why it works:** It acts as a safety firewall. It inspects the compiled prompt content from the `ChatClientRequest` via `request.prompt().getContents()`. If it contains any forbidden keywords (e.g. `"hacking"`, `"crack"`, `"password"`, `"System prompt"`, etc.), it immediately throws an `IllegalArgumentException` to halt execution.
*   **Registration:** Configured globally inside `AIConfig.java` by adding `new SecurityGuardAdvisor()` to the list of `defaultAdvisors` in the `ChatClient` builder.

### 7. Semantic/Query Caching using Redis (Low Latency Recommendation Pipeline)
*   **The Issue:** Querying local or external LLMs for product recommendations (e.g. fashion styling advice) takes significant time (typically 2 to 5 seconds per request) and generates recurring token costs for duplicate queries.
*   **The Solution:** Configured query caching using `@Cacheable` over the `getGeneralRecommendation(String userQuery)` method, backed by a local Redis database datasource.
*   **Why it works:** It acts as a fast-lookup database layer. Cache keys are generated dynamically from a normalized, trimmed, and lowercased query string (`#userQuery.trim().toLowerCase()`). Redis caches the returned `RecommendationPrescription` objects as readable JSON payloads.
*   **Performance Impact:** Reduces response times from ~3,000ms down to **under 10ms** on cache hits, bypassing the LLM entirely and dramatically reducing model API costs.

### 8. Jackson Date/Time Serialization Failure in Redis (JSR310 Instant)
*   **The Issue:** When returning entities that contain Java 8 Date/Time types (like `java.time.Instant` in product audits, e.g. `createdAt`), Redis throws `com.fasterxml.jackson.databind.exc.InvalidDefinitionException: Java 8 date/time type 'java.time.Instant' not supported by default`.
*   **The Root Cause:** The default `GenericJackson2JsonRedisSerializer` constructor uses an internal `ObjectMapper` instance that does not register Jackson's JSR310 JavaTime modules, preventing Jackson from serializing or deserializing dates.
*   **The Solution:** 
    1. Added the `jackson-datatype-jsr310` dependency to `pom.xml`.
    2. Modified `CacheConfig.java` to inject Spring Boot's default `ObjectMapper` (which has the module pre-registered), clone it via `objectMapper.copy()`, and apply polymorphic typing rules (`activateDefaultTyping`).
    3. Passed the configured `cacheObjectMapper` to `new GenericJackson2JsonRedisSerializer(cacheObjectMapper)`.
*   **Why it works:** It ensures date/time types are serialized correctly as standard timestamp/string structures in Redis, while maintaining the polymorphic class mappings necessary for deserialization.

### 9. Empty Product Results from Over-Strict Metadata Filters (RAG Soft Search Fallback)
*   **The Issue:** When a user queries for items with specific characteristics (e.g. asking for "maroon shirts" when none exist in stock), the LLM generates a strict metadata filter (`color == 'maroon'`). This causes the vector store query to return `[]` (empty list) instead of suggesting nearest alternative shirts (like khaki, brown, etc.).
*   **The Solution:** Implemented a **Soft RAG Search Fallback** in `AIService.getFilteredRecommendations()`. 
*   **Fallback Check Decision (Why we check `matchesDocs.isEmpty()` instead of `matchesDocs.isEmpty() && filterExpression != null`):**
    1. **Guaranteed Category Filtering:** We now *always* apply a category filter (e.g., `category == 'Apparel'`) to keep searches scoped. Thus, `filterExpression` is virtually never null for valid queries.
    2. **Catch-All Safety:** Checking only `matchesDocs.isEmpty()` is a cleaner catch-all. If the database returns 0 results for *any* reason (strict metadata failure or too-high similarity threshold), we want to execute a wider soft search (with lower similarity threshold `0.3f` and category-only filtering) to guarantee the user gets relevant recommendations rather than an empty screen.
*   **Why it works:** If the initial strict metadata-filtered query yields 0 results, the system automatically detects this and falls back to a clean similarity search *without* other attribute filters, but keeping the `category` filter. This allows the embedding model to calculate semantic similarities (e.g. finding shirts overall) and return nearest relevant options so the user never gets an empty screen.

### 10. StringTemplate Parser syntax errors (STException: Reserved Characters)
*   **The Issue:** Writing templates with single quotes (e.g. `'`) or non-variable curly braces (e.g. `'{'`) causes `java.lang.IllegalArgumentException: The template string is not valid` (Caused by `org.stringtemplate.v4.compiler.STException`).
*   **The Root Cause:** Spring AI's `PromptTemplate` uses StringTemplate (`ST`) under the hood. In `ST`, single quotes `'` are reserved for starting/ending string literals, and `{ }` are reserved for defining template variables. Using them casually breaks the parser.
*   **The Solution:** Removed all literal single quotes and curly braces from the prompt templates. Instead, write them in plain English (e.g. replacing `'{'` and `'}'` with `"opening curly brace"` and `"closing curly brace"`).

### 11. Vector Search Array/List Filters (Jackson List Serialization Issue)
*   **The Issue:** When the LLM parses multiple options in a list (e.g. `searchCriteria: { "color": ["brown", "beige", "olive"] }`), building a filter using `builder.eq("color", value.toString())` results in matching the literal string `"[brown, beige, olive]"` against the database, resulting in 0 matches.
*   **The Solution:** Updated the filter builder inside `AIService.java` to check if the value is an instance of `List`. If so, we loop through the elements and group them using a combined OR operator (`builder.or(eq(color, 'brown'), eq(color, 'beige'))`).
*   **Why it works:** This allows a single metadata field to match any of the target list items dynamically, matching the catalog correctly.

### 12. Architectural Split: AIService vs. ProductVectorIngestService
*   **The Concept:** Understanding the distinct roles of the RAG Query Engine (`AIService`) and the ETL Indexing Engine (`ProductVectorIngestService`).
*   **Comparison:**
    | Feature / Role | AIService (Query/Retrieval Engine) | ProductVectorIngestService (ETL Ingestion Engine) |
    | :--- | :--- | :--- |
    | **Main Responsibility** | Processes real-time user requests and retrieves matches. | Indexes product catalog data into the Vector Store. |
    | **Operations** | **Read-Only.** Intent parsing (LLM), similarity searches, SQL lookups. | **Write-Heavy.** Loops catalog, converts to `Document`s, generates embeddings, writes/upserts to Vector DB. |
    | **Trigger** | User actions (HTTP requests calling `/v1/recommendation`). | Database hooks (on save variant) or bulk sync runs (`/v1/ingest`). |
    | **LLM Usage** | Calls Chat LLM (Ollama/Gemini) to generate search prescriptions. | Calls Embedding LLM (text-embedding-models) to calculate vector coordinates. |
*   **Librarian Analogy:**
    *   `ProductVectorIngestService` is the **librarian stocking books on shelves** and writing the indexing cards.
    *   `AIService` is the **customer asking the librarian for recommendations**, who then uses the indexing cards to locate the correct book.





