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






### 13. Case Sensitivity in Vector Database Metadata (0 Results Match)
*   **The Issue:** The LLM intent parser successfully extracted search parameters (e.g., {"shape": "Cat eye"}), but the strict vector similarity search returned 0 matches, forcing an unfiltered category fallback that returned irrelevant items (like Shirts instead of Sunglasses).
*   **The Root Cause:** JSON metadata keys in Vector Stores are case-sensitive. The dynamic JSON keys stored in the database had uppercase letters (e.g., "Shape": "Cat eye"), which were ingested directly into the Vector Store metadata. When the LLM produced lowercase keys ("shape"), the FilterExpressionBuilder.eq("shape", "Cat eye") failed to match the exact key casing.
*   **The Solution:** 
    1. Lowercase keys during ETL ingestion (ProductVectorIngestService): metadata.put(field.getKey().toLowerCase(), field.getValue().asText());
    2. Lowercase LLM output keys during query building (AIService): String key = entry.getKey().toLowerCase();
*   **Why it works:** This creates a universal standard for dynamic schema processing, ensuring that user intent queries and vector metadata keys always match flawlessly regardless of how the product was typed out in the database.

### 14. Multimodal Inputs in Spring AI 1.0.0 (Handling Images/Selfies)
*   **The Goal:** Analyze an image upload (e.g., a selfie) to recommend products (e.g., detecting face shape and translating it into sunglass shapes).
*   **The Issue:** Extracting data from images in a Java backend used to require messy ML/Python dependencies (like MediaPipe).
*   **The Solution:** Leveraged Spring AI's native **Multimodality** features to pass the uploaded MultipartFile directly to a vision-capable LLM (like LLaVA via Ollama).
*   **Implementation Steps:**
    1. **Convert to Spring AI Media:** Media media = new Media(MimeTypeUtils.IMAGE_JPEG, new ByteArrayResource(image.getBytes()));
    2. **Use the Builder Pattern for UserMessage:** In Spring AI 1.0.0, passing Media via standard constructors is restricted. You must use the Builder pattern:
       `java
       UserMessage userMessage = org.springframework.ai.chat.messages.UserMessage.builder()
           .text(userQuery)
           .media(media)
           .build();
       `
    3. **Prompt Engineering:** Include strict translation rules in the System Prompt to bridge the gap between image analysis and database parameters (e.g., IF face is "Round" -> shape MUST BE "Square").
*   **Why it works:** The LLM acts as both the Face Shape Analyzer and the Intent Parser simultaneously, keeping the Java backend lightweight without complex external dependencies.

### 15. Vector Search Fallback Logic (Preventing Category Crossovers)
*   **The Issue:** When a strict metadata filter (e.g. `shape == 'Cat eye'`) yielded 0 results, the system fell back to a broader search filtered only by `category` (e.g. `Fashion`). Because "Fashion" is too broad, a search for missing eyewear sometimes returned completely irrelevant items like Shirts or Shoes.
*   **The Solution:** 
    1. Added `subCategory` to the Vector Store ingestion metadata and the LLM's `RecommendationPrescription` output.
    2. Updated the fallback logic to prioritize the `subCategory` (e.g. `subCategory == 'Eyewear'`).
    3. Retained the `category` filter as an `else if` safety net.
*   **Why the Safety Net is Required:** If the LLM generates a valid `category` but leaves `subCategory` as `null` (e.g. for vague queries like "show me cool stuff"), passing a `null` filter into the Vector Store executes an unbounded search across the entire database, potentially returning Refrigerators for a Fashion query. The `else if` prevents this.

### 16. Handling LLM JSON Wrapping (All Null Fields in DTO)
*   **The Issue:** The LLM generated a perfectly valid JSON, but the Spring AI `BeanOutputConverter` mapped all fields in the Java DTO to `null`.
*   **The Root Cause:** Spring AI expects the generated JSON fields to sit at the root level of the response. However, small LLMs (like LLaVA) occasionally wrap the entire output inside a parent key, like `{"prescription": { ... }}`. Since the parser doesn't find the expected keys at the root, it defaults them all to `null`.
*   **The Solution:** Added a manual unwrapping step before calling `converter.convert()`.
    ```java
    ObjectMapper mapper = new ObjectMapper();
    JsonNode rootNode = mapper.readTree(rawJsonResponse);
    if (rootNode.has("prescription")) {
        rawJsonResponse = rootNode.get("prescription").toString();
    }
    ```
*   **Why it works:** It acts as a middleware cleaner, detecting and extracting the core payload so Jackson can map the DTO properties correctly.

### 17. Strict Metadata Filters vs. Semantic Vector Search ("Rectangle" vs "Rectangular")
*   **The Issue:** The LLM output `searchCriteria: {"shape": ["Rectangular"]}`, but the strict metadata filter yielded 0 results because the actual product in the database was labeled `"Rectangle"`. The user expected the AI to know they are similar.
*   **The Root Cause:** Vector similarity only applies to the *text embedding* (the dense vectors). Metadata filters (`FilterExpressionBuilder.eq()`) execute like strict SQL `WHERE` clauses (e.g., `WHERE shape = 'Rectangular'`). The database doing the filtering is not an AI and only performs exact string matching.
*   **The Solution:** 
    1. **Best Practice:** Standardize the database catalog so terms are consistent.
    2. **Prompt Engineering Fix:** Update the LLM rules to output all variations of the term so the filter executes an `OR` query. E.g.: `IF face is "Round" -> shape MUST BE "Square", "Rectangular", or "Rectangle"`. This results in `shape == 'Square' OR shape == 'Rectangular' OR shape == 'Rectangle'`.

### 18. DJL Engine Translation (ModelNotFoundException)
*   **The Issue:** When attempting to load the Face Landmarker model, DJL threw `ai.djl.repository.zoo.ModelNotFoundException: No matching default translator found.`
*   **The Root Cause:** DJL's ONNX engine natively processes raw math arrays called `NDList`. By setting the Criteria types to `Image` and `float[]` without providing a custom `Translator`, the engine crashed because it didn't know how to convert Java pixels into an ONNX tensor matrix.
*   **The Solution:** Temporarily switch the Criteria builder types to `<NDList, NDList>` to allow the model to load into memory natively, deferring the image translation logic to a dedicated Java class (Phase 5).

### 19. Google .task vs Raw .onnx (ORT_INVALID_PROTOBUF)
*   **The Issue:** Microsoft's OnnxRuntime engine crashed on startup with `ORT_INVALID_PROTOBUF` when trying to load `face_landmarker.task`.
*   **The Root Cause:** The Google `.task` file is actually a zip bundle containing TensorFlow Lite models and metadata. Microsoft's C++ ONNX engine strictly requires a raw `.onnx` protobuf file.
*   **The Solution:** To achieve a pure Java ONNX architecture, you must download a community-converted `.onnx` Face Mesh model instead of using Google's zipped `.task` bundle.

### 20. Spring Boot @PostConstruct Path Resolution (FileNotFoundException)
*   **The Issue:** Changing the code to point to `models/face_landmarker.onnx` caused a total Spring Boot crash on startup: `FileNotFoundException: class path resource [models/face_landmarker.onnx] cannot be resolved to URL`. This caused cascading failures blaming the `JwtAuthenticationFilter`.
*   **The Root Cause:** When `new ClassPathResource().getURI()` runs inside a `@PostConstruct` block, Spring verifies the file physically exists on the hard drive before booting. Since the `.onnx` file hadn't been downloaded yet, the bean failed to initialize, crashing the `ApplicationContext`.
*   **The Solution:** Revert the string to point to an *existing* file (like `.task`), even if you comment out the `loadModel()` logic, just so Spring Boot can successfully resolve the URI and start the server.

### 21. Decoupling AI Rules via the Strategy Pattern (Zero LLM Prompt Bloat)
*   **The Issue:** We were relying on the LLM to follow strict rules mapped in the System Prompt (e.g., `IF face is "Round" -> shape MUST BE "Square"`). LLMs often ignore these constraints, resulting in hallucinations and bad product recommendations. Furthermore, placing these rules in the prompt consumes expensive tokens and bloats the request latency.
*   **The Root Cause:** LLMs are probabilistic text generators, not deterministic math engines. They should not be trusted with strict business logic or rigid data mapping.
*   **The Solution:** Extract the business logic completely out of the LLM prompt and into a native Java **Strategy Pattern** Rule Engine.
    *   Created `RecommendationRule.java` (Interface).
    *   Created `EyewearRuleEngine.java` (Implementation).
*   **Staff-Level Architecture Benefits:**
    1. **Zero LLM Prompt Bloat:** We no longer waste tokens or processing time trying to teach the LLM our product catalog logic.
    2. **100% Deterministic:** Java executes the `switch(faceShape)` block flawlessly in 1 millisecond. It is mathematically impossible for Java to hallucinate the wrong frame shape.
    3. **Open/Closed Principle:** The architecture is now *open for extension but closed for modification*. If we launch a "Makeup Recommendation" feature next month based on Skin Tone, we do not need to rewrite the AI endpoint or the `EyewearRuleEngine`. We simply create a new `MakeupRuleEngine` that implements the `RecommendationRule` interface.

### 22. Spring AI SearchRequest API Changes
*   **The Issue:** Attempting to compile `SearchRequest.defaults()` resulted in an undefined method error.
*   **The Root Cause:** In recent versions of Spring AI (1.0.0+), the Vector Store API deprecated the `defaults()` method in favor of the standard Builder pattern for cleaner query construction.
*   **The Solution:** Update the syntax to use `SearchRequest.builder().query("...").topK(5).filterExpression(...).build()`.

---

### 23. Phase 8 — LLM Hallucination When Context is Empty
*   **The Issue:** When the Vector DB returned 0 matching products, the `{context}` variable passed to the LLM was empty. The LLM panicked, ignored the strict rules, and hallucinated a completely different product (a "blazer") to try and be helpful.
*   **The Root Cause:** LLMs fill silence with guesses. An empty context gives the model permission to invent.
*   **The Solution:**
    1.  **Guard the Prompt:** Always add an explicit fallback instruction in the System Prompt:
        ```
        If the context above is EMPTY, you must apologize and say we currently do not have any {faceShape} compatible frames in stock. Do NOT recommend any products.
        ```
    2.  **Add a Soft Fallback Search:** If the strict filter (e.g., `shape=aviator AND subcategory=Eyewear`) returns 0 results, automatically retry with a softer query that only filters by category:
        ```java
        if (results.isEmpty()) {
            SearchRequest fallbackRequest = SearchRequest.builder()
                .query(query).topK(5).similarityThreshold(0.3f).build();
            results = vectorStore.similaritySearch(fallbackRequest);
        }
        ```
*   **Key Lesson:** Never let LLMs see an empty context without explicit instructions on how to handle it.

---

### 24. Vector Store Metadata Filter — Case Sensitivity Pitfall
*   **The Issue:** The Vector Search returned 0 results even though eyewear products existed in the database.
*   **The Root Cause:** In `ProductVectorIngestService.java`, the metadata was ingested using the exact field name `subCategory` (capital "C") and the database value `Eyewear` (capital "E"). But our `FilterExpression` in `AIService.java` was querying using `builder.eq("subcategory", "eyewear")` — all lowercase. The filter used strict equality matching, so it silently rejected every single product.
*   **The Solution:** Always ensure the key AND value in your `FilterExpression` exactly match the casing of what was stored during ingestion.
    ```java
    // WRONG — was silently filtering out all results:
    builder.eq("subcategory", "eyewear")
    // CORRECT — matches the actual ingested metadata:
    builder.eq("subCategory", "Eyewear")
    ```
*   **Key Lesson:** When debugging "0 products returned", always check the ingestion service to see the exact casing of the metadata keys and values.

---

### 25. DJL ModelLoader — Input Type Mismatch (Image vs NDList)
*   **The Issue:** `The method analyzeFace(NDList) in the type ModelLoader is not applicable for the arguments (Image)`.
*   **The Root Cause:** When we originally scaffolded `ModelLoader.java`, the DJL Predictor was typed as `Predictor<NDList, NDList>`. But the correct production flow accepts a raw DJL `Image` object and a `Translator` converts it to a Tensor internally. Using `NDList` as input requires the caller to manually convert the image first.
*   **The Solution:** Change the entire Predictor and ZooModel generic types from `<NDList, NDList>` to `<Image, NDList>`, and wire a custom `Translator` that handles the raw-pixel-to-tensor conversion automatically:
    ```java
    private Predictor<Image, NDList> faceLandmarkPredictor;
    private ZooModel<Image, NDList>  faceLandmarkModel;
    Criteria<Image, NDList> criteria = Criteria.builder()
        .setTypes(Image.class, NDList.class)
        .optTranslator(translator) // ← handles resize, normalize, CHW reorder
        .build();
    ```

---

### 26. ONNX Runtime — Opset Version Incompatibility
*   **The Issue:** `ORT_FAIL — ONNX Runtime only *guarantees* support for models stamped with official released onnx opset versions. Opset 21 is under development... Current official support for domain ai.onnx is till opset 20.`
*   **The Root Cause:** The `face_landmark_detector.onnx` file in the `models/onnx/` directory was compiled using the bleeding-edge ONNX **Opset 21** schema. The Java library `onnxruntime:1.17.1` only officially supported up to Opset 20.
*   **The Solution:** Bump the `com.microsoft.onnxruntime` dependency version in `pom.xml` from `1.17.1` → `1.18.0`. Version 1.18.0 added full production support for Opset 21.
    ```xml
    <dependency>
        <groupId>com.microsoft.onnxruntime</groupId>
        <artifactId>onnxruntime</artifactId>
        <version>1.18.0</version>
    </dependency>
    ```
*   **Key Lesson:** When downloading new AI models from community hubs, always check the model's ONNX Opset version first and match it to the library version that supports it.

---

### 27. DJL + ONNX — NDArray UnsupportedOperationException (Missing Math Backend)
*   **The Issue:** `java.lang.UnsupportedOperationException: This NDArray implementation does not currently support this operation` — thrown when calling `.div()` or `.transpose()` inside the DJL Translator.
*   **The Root Cause:** This is a fundamental DJL architecture limitation. The ONNX Runtime NDManager (`OrtNDManager`) is a *model execution* engine, not a *tensor math* engine. It knows how to run an `.onnx` graph, but it does NOT have implementations for raw tensor operations like `.div(255f)`, `.transpose()`, or `NDImageUtils.resize()`. Those operations have no ONNX C++ implementation.
*   **The Solution:** Add the `pytorch-engine` as a `runtime` dependency alongside `onnxruntime-engine`. DJL is smart enough to automatically delegate any unsupported math operation to PyTorch's NDManager, then hand the normalized tensor back to ONNX for model execution:
    ```xml
    <dependency>
        <groupId>ai.djl.pytorch</groupId>
        <artifactId>pytorch-engine</artifactId>
        <version>0.27.0</version>
        <scope>runtime</scope>
    </dependency>
    ```
*   **Key Lesson:** In production DJL pipelines, `onnxruntime-engine` alone is never sufficient when your Translator does any preprocessing math. Always include a full math backend (`pytorch-engine` or `mxnet-engine`) alongside it.

---

### 28. Hardcoded Mock Values — Always Document Them Explicitly
*   **The Issue:** The Vision Pipeline was always classifying any uploaded photo as `RECTANGLE`, regardless of the actual person's face shape.
*   **The Root Cause:** During the architectural Phase 5 demo, we hardcoded `float faceHeight = 18.2f` in `FaceAnalyzer.java`. The ratio `18.2 / 14.5 = 1.25` always falls into the `RECTANGLE` branch of the classifier. Because we were focused on architecture and not real image processing, this mock was never removed.
*   **The Solution:** The mock values must be replaced with real Euclidean distance calculations once a working `.onnx` model is loaded. The real production code extracts actual `(X, Y)` coordinates from the landmark `float[]` array:
    ```java
    float foreheadY = landmarks[10 * 3 + 1];   // Landmark 10 = top of forehead
    float chinY     = landmarks[152 * 3 + 1];  // Landmark 152 = bottom of chin
    float leftX     = landmarks[234 * 3];      // Landmark 234 = left cheek
    float rightX    = landmarks[454 * 3];      // Landmark 454 = right cheek
    double realHeight = Math.sqrt(Math.pow(chinX - foreheadX, 2) + Math.pow(chinY - foreheadY, 2));
    double realWidth  = Math.sqrt(Math.pow(rightX - leftX, 2)   + Math.pow(rightY - leftY, 2));
    ```
*   **Key Lesson:** Always tag hardcoded mock values with a clear `// TODO: REMOVE — ARCHITECTURE MOCK ONLY` comment so they are never shipped to production.

---

### 29. DJL/ONNX — "Native resource has been released already" Memory Leak
*   **The Issue:** `java.lang.IllegalStateException: Native resource has been released already` when attempting to call `toFloatArray()` on an `NDArray`.
*   **The Root Cause:** We were trying to extract the Java `float[]` *after* the `Predictor.predict()` method returned the `NDList`. However, DJL's `Predictor` automatically manages memory and closes the C++ ONNX NDManager scope as soon as `predict()` completes. This leaves the Java `NDList` holding "zombie" pointers to C++ memory that has already been garbage collected.
*   **The Solution:** The raw float arrays must be extracted *inside* the `Translator.processOutput()` method while the C++ tensor is still actively locked by the Predictor!
    ```java
    // 1. Change Translator generic to output float[] directly
    public float[] processOutput(TranslatorContext ctx, NDList list) {
        // 2. Extract primitive floats while the C++ memory is still alive!
        return list.get(0).toFloatArray(); 
    }
    ```
*   **Key Lesson:** Never return an `NDList` or `NDArray` from a Translator if you intend to use it outside the Predictor's `try-with-resources` block. Always map C++ tensors to Java primitives (`float[]`, `String`) inside `processOutput`.

---

### 30. LLM Persona Confusion — Avoid Conditional Logic in Prompts
*   **The Issue:** The LLM's explanation output contained weird numbered lists: `1. We currently do not have any OVAL compatible frames. 2. The cat eye sunglasses complement your face...`
*   **The Root Cause:** Weaker LLMs (and sometimes even GPT-4) struggle with multi-path conditional logic embedded in the prompt (e.g., `1. If context is empty, apologize... 2. If not empty, explain...`). The LLM treated the instructions as a template and outputted both paths sequentially.
*   **The Solution:** Do not use the LLM as a router. Move the `if/else` logic into Java, and construct a dynamic, single-path system prompt before calling the LLM.
    ```java
    String systemPrompt;
    if (context.isEmpty()) {
        systemPrompt = "Apologize that we have 0 frames in stock.";
    } else {
        systemPrompt = "Explain why these specific frames look good: " + context;
    }
    ```
*   **Key Lesson:** Keep LLM prompts purely focused on generating text for a *single* scenario. Execute the branching logic in the Java backend.

---

### 31. Vector Store vs Postgres Sync (Ghost Products)
*   **The Issue:** The user manually inserted a record for a `Rectangle` frame into the Vector Database (Qdrant/Redis) for testing, but the `AIService` API returned 0 results.
*   **The Root Cause:** The Vector DB successfully retrieved the product, but the Spring Boot backend performs a safety check against the transactional Postgres database (`variantsRepository.findById()`). Because the product only existed in the Vector DB and not in Postgres, it was flagged as a "ghost product" and safely filtered out of the final response.
*   **The Solution:** In an enterprise e-commerce system, this is actually the **correct and desired behavior**. Never trust the Vector DB as the source of truth for inventory. 
*   **Key Lesson:** When testing Vector Search, ensure the `variantId` metadata matches a valid, active primary key in your relational database.

---

### 32. Deterministic AI Math on 2D Line Drawings vs Real Photos
*   **The Issue:** The MediaPipe ONNX model classified a 2D line drawing of a "Round" face as an `OVAL` face due to mathematically stretched height ratios.
*   **The Root Cause:** Real human faces have shadows, a distinct hairline, and cheekbone depth. 2D line drawings lack this depth, causing the ONNX 3D mesh model to severely flatten or stretch the Z and Y coordinates, leading to distorted `Height / Width` ratios (e.g., calculating a 1.07 ratio for an Oval).
*   **The Solution:** Always test production Computer Vision models with photorealistic human portraits (AI-generated or real photography) rather than simple 2D illustrations. Use realistic biological threshold math (e.g., Human `Oval` ratio > `1.35`, `Round` ratio < `1.25`).
*   **Key Lesson:** A deterministic mathematical pipeline is only as good as the physical dimensions of the input. Don't hack the math thresholds to pass a bad test image; fix the test image to match reality.

---

### 33. Vector Metadata Consistency — The Database Sanitization Interceptor
*   **The Issue:** The Vector DB search was highly brittle. A product saved as `"Shape": "Rectangular"` would fail a filter querying for `"shape": "rectangle"`.
*   **The Root Cause:** E-commerce catalogs are often updated by humans or external data feeds with inconsistent casing (e.g. `Rectangle`, `rectangle`, `RECTANGLE`). If the RAG (Retrieval-Augmented Generation) pipeline's exact metadata filter doesn't perfectly match the casing stored in the database, the Vector Store will return 0 matches.
*   **The Solution:** Use JPA Lifecycle Hooks (`@PrePersist` and `@PreUpdate`) directly on the `ProductVariants` entity. Before any product touches PostgreSQL, we intercept the `JsonNode variantAttributes`, iterate through the JSON tree, and force all keys and String values to `.toLowerCase()`.
    ```java
    @PrePersist
    @PreUpdate
    public void standardizeJsonMetadata() {
        // Iterate through variantAttributes and lowerCase() keys and String values
    }
    ```
*   **Key Lesson:** Never trust raw database records when performing exact metadata matches in Vector Databases. Always sanitize and standardize data at the Entity layer *before* it gets ingested into Postgres and the Vector Store.

---

### 34. Scalable LLM Conversations — Redis Chat Memory
*   **The Issue:** The AI Stylist could not scale beyond a single Spring Boot server instance, and ran the risk of crashing the server with `OutOfMemory` errors if thousands of users started chatting simultaneously.
*   **The Root Cause:** The `aiConfig.java` was using `InMemoryChatMemoryRepository`, which stores the entire LLM conversation history in a local Java `ConcurrentHashMap`. In a multi-instance (load-balanced) deployment, if User A talks to Server 1, Server 2 has no memory of the conversation.
*   **The Solution:** Externalize the conversational state to a distributed cache (Redis). We built a `RedisChatMemoryRepository` implementing Spring AI's `ChatMemoryRepository` to store the list of LLM `Message` objects in Redis, keyed by `conversationId`, with a 24-hour TTL (Time-To-Live).
    ```java
    redisTemplate.opsForValue().set(PREFIX + conversationId, existingMessages, 24, TimeUnit.HOURS);
    ```
*   **Key Lesson:** Never use `InMemory` repositories for conversational RAG applications in production. Always offload stateful LLM context to Redis or a database to allow for stateless, infinitely scalable Spring Boot application instances.

---

### 35. Hybrid Search Pipeline (Reciprocal Rank Fusion)
*   **The Concept:** Combining the "vibes" of Semantic Vector Search with the "precision" of Lexical Keyword Search.
*   **How we implemented it previously:** The `AIService` relied 100% on the MariaDB Vector Store (`vectorStore.similaritySearch(searchRequest)`). This was great for matching meaning (e.g., "summer shirt" matching a "lightweight cotton tee"), but it was terrible at exact string matching. If a user searched for an exact brand name or SKU, the Vector DB often missed it because text embeddings don't encode arbitrary letter combinations well.
*   **How we implemented it now:** We upgraded `executeVectorSearch` to run **Hybrid Search**.
    1.  **Lexical Search (Postgres):** Added `@Query("... LIKE %:keyword% ...")` to `ProductVariantsRepository.java` to fetch exact string matches for product names and categories.
    2.  **Semantic Search (MariaDB Vector):** Retained the existing Vector DB similarity search.
    3.  **Reciprocal Rank Fusion (RRF):** Merged the two lists of results in Java using the RRF algorithm. 
*   **Why we use this method (RRF):** RRF assigns a score to each product based on its rank in both the Semantic and Lexical lists. The formula `score = 1 / (k + rank)` ensures that if a product is highly ranked by *both* the Vector DB and the standard SQL DB, its score skyrockets, pushing it to the very top of the final recommendations list. This guarantees both semantic understanding and exact-keyword precision.

---

### 36. Chat Memory Serialization (NotSerializableException)
*   **The Issue:** Storing Chat History in Redis crashed with `IllegalArgumentException: Content must not be null` (when using Jackson JSON) and `NotSerializableException: UserMessage` (when using Java JDK Serialization).
*   **The Root Cause:** Spring AI's `UserMessage` and `SystemMessage` objects do not implement `java.io.Serializable`, nor do they have default empty constructors for Jackson JSON mapping.
*   **The Solution (DTO Pattern):** Completely decoupled the Spring AI objects from Redis by creating a `MessageDto` class inside `RedisChatMemoryRepository`. 
    1.  **Write:** Iterate through `List<Message>`, convert them to `List<MessageDto>`, and store the DTOs in Redis using JDK Serialization.
    2.  **Read:** Retrieve `List<MessageDto>` from Redis, and map them back into fresh `UserMessage`, `SystemMessage`, or `AssistantMessage` objects.
*   **Key Lesson:** Never assume complex third-party library objects can be directly serialized to a cache or database. Always use intermediate DTOs for persistent storage.

---

### 37. Chat Memory Bleed in Stateless APIs (The LLM Echo)
*   **The Issue:** When sending a new query (e.g. "I need something for a summer beach party") via Postman, the LLM returned the exact same JSON search criteria as the previous query ("Ray-Ban").
*   **The Root Cause:** In `AIConfig.java`, we configured `MessageChatMemoryAdvisor` as a default advisor. Without explicitly passing a `conversationId` per HTTP request, Spring AI maps every request to the `"default"` conversation. The LLM saw the previous "Ray-Ban" query in its context window and stubbornly echoed it into the new response, refusing to start fresh.
*   **The Solution:** An Intent Parser (the part of the pipeline that strictly translates a query to JSON) should be 100% stateless. We overrode the Chat Memory Advisor *just* for the `chatClient.prompt()` call inside `getGeneralRecommendation()` by injecting a random UUID:
    ```java
    .advisors(a -> a.param("chat_memory_conversation_id", java.util.UUID.randomUUID().toString()))
    ```
*   **Key Lesson:** RAG pipelines have different phases. The final "Chat" phase is stateful and uses memory. The initial "Intent Parsing" phase must be strictly stateless to avoid context bleed from previous queries.

---

### 38. Normal Pipeline Hardening (Abort Bug & Taxonomy Injection)
*   **The Issue:** The normal text search pipeline suffered from brittle edge cases. If the LLM hallucinated an invalid category (like "Sunglasses" instead of "Fashion"), or if the Vector DB returned 0 results because of an overly strict metadata filter on shape/color, the system would immediately abort the search and skip the Lexical Postgres fallback entirely.
*   **The Solution:**
    1.  **Taxonomy Injection:** Passed the exact list of valid `productCategory` and `subCategory` mappings into the `AIService` System Prompt so the LLM is forced to pick from a restricted set.
    2.  **Soft Semantic Filtering:** Modified `executeVectorSearch` to apply strict `.eq()` filters ONLY for top-level categories. Nested criteria (like shape, color) are now appended directly to the `semanticQuery` string. This allows the Vector DB to find the *closest* semantic match without failing on 0 results.
    3.  **Abort Bug Fix:** Removed the `if (variantIds.isEmpty()) return;` check. The pipeline now proceeds to run the Lexical Search fallback using the extracted keywords even if the Vector Search fails completely.

---

### 39. Vision Pipeline Hardening (Category Scope & RRF Lexical Fallback)
*   **The Issue:** The Vision AI pipeline (`getVisionFilterRecommendationResponse`) was isolated from the primary search engine's safety mechanisms. It lacked a strict category filter (meaning a search for "Round" face frames could accidentally return a circular coffee table) and it completely skipped Lexical Search, making it impossible to find exact product names/brands if the user typed them in alongside the photo.
*   **The Solution:**
    1.  **Category Scoping:** Injected a hardcoded `category == 'Fashion' AND subCategory == 'Eyewear'` filter into the `FilterExpressionBuilder` before calling the Vector DB.
    2.  **Hybrid RRF Integration:** Copied the Reciprocal Rank Fusion (RRF) logic from the text pipeline into the Vision pipeline. It now concurrently runs a pure SQL Lexical Search (`variantsRepository.searchLexical(query)`) and mathematically merges the score with the Vector Search results.
