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

