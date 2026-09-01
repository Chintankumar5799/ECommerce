# AI Engineering Audit & Production Readiness Evaluation

**Auditor:** Principal AI Architect & Principal Engineer  
**Target Architecture:** Spring AI on Spring Boot Monolith  
**Focus:** AI Engineering & LLM Operations (LLMOps)

---

## Executive Summary Scorecard

| Section | Score | Status |
| :--- | :---: | :--- |
| **1. LLM Integration** | **8 / 10** | Strong usage of ChatClient, streaming, and tool execution. |
| **2. AI Architecture** | **7 / 10** | Prompts are externalized; Resilience4j circuit breakers are implemented. |
| **3. RAG Pipeline** | **7 / 10** | Pre/post-retrieval transformation pipelines are wired; MariaDB Vector Store is isolated. |
| **4. AI Agents** | **4 / 10** | Tool calling loops are present; missing state machines, planning, and guardrails. |
| **5. Model Context Protocol (MCP)**| **0 / 10** | **Pending.** Currently using local tools; no MCP Client/Server integration. |
| **6. AI Security** | **3 / 10** | Simple SafeguardAdvisor is configured; missing input sanitization, PII filters, and output guards. |
| **7. AI Production Readiness** | **4 / 10** | Basic logging is present; missing distributed LLM tracing, rate limiting, caching, and cost monitoring. |
| **8. Scalability & Design** | **6 / 10** | Thread-pool isolation and database segmenting are good; memory pipelines are in-process. |

---

## 1. LLM Integration

### Score: 8 / 10

* **Chat Completion (9/10):** Successfully uses the Spring AI `ChatClient` abstraction (`chatClient.prompt().call().content()`), decoupling the model logic from vendor-specific APIs.
* **Streaming Responses (10/10):** Properly utilizes WebFlux/Reactive types (`Flux<String>`) in `streamingChatBox` to stream response chunks back to the client.
* **Structured Output & JSON Schema (2/10):** You are returning raw text or Spring AI wrapper entities. You are missing structured entity parsing using `.entity(new ParameterizedTypeReference<T>() {})` or mapping responses directly to custom DTO schemas.
* **Function & Tool Calling (9/10):** Implemented cleanly via `@Tool` annotations on `EmailTool`, `TicketDatabaseTool`, and `SimpleDateTimeTool`. The agent successfully executes database lookups and triggers mock email dispatches dynamically.
* **System Prompt & Prompt Engineering (8/10):** Externalized prompt templates (`.st` files) are used dynamically. Variables are mapped correctly using Spring AI `PromptTemplate`.
* **Context Window & Memory (8/10):** Stateful chat history is maintained using `MessageChatMemoryAdvisor`. You have configurations for both an `InMemoryChatMemoryRepository` and a `JdbcChatMemoryRepository`.

#### **What is Missing:**
* **JSON Schema Enforcement:** Missing structured outputs. In production, LLMs frequently return malformed JSON unless locked down via structural constraints or schema-validated response formats.
* **Context Truncation Strategy:** No context token counter is active. If the conversation grows long, it will overflow the context window of local models, causing connection crashes.

---

## 2. AI Architecture

### Score: 7 / 10

* **Prompt Separation (10/10):** Prompts are completely separated from Java code and loaded as classpath resources from `src/main/resources/prompts/`.
* **Prompt Versioning (2/10):** Prompts are stored statically in source control. There is no dynamic registry (like Langfuse, Prompt Registry, or custom DB routing) to hot-swap system prompts without redeploying the application.
* **AI Service Layer (9/10):** Business logic is correctly abstracted inside `AIService.java` and `ChatService.java`.
* **Retry Strategy & Timeout Handling (8/10):** Integrated Resilience4j `@CircuitBreaker(name = "ollamaService")` around client calls, with a safe fallback response method to prevent application crashes when the LLM server is unresponsive.
* **Token Limits & Cost Optimization (2/10):** Currently configured to use local Ollama, which is free. However, there is no code to track tokens, enforce budget caps, or optimize costs if migrating to paid models (e.g., OpenAI/Claude).
* **Logging (7/10):** Implemented `SimpleLoggerAdvisor` which prints requests and responses to standard server logs.

#### **What is Missing:**
* **Model Fallbacks:** The circuit breaker returns a static fallback string. It should fall back to a lighter, faster, or secondary model (e.g., falling back from a local heavy model to a lightweight API model).
* **Dynamic Parameter Overrides:** Temperature, top-p, and max tokens are hardcoded or left to default. They should be configurable per request type.

---

## 3. Retrieval-Augmented Generation (RAG)

### Score: 7 / 10

* **Embedding (8/10):** Successfully uses the Spring AI `EmbeddingModel` abstraction to convert documents to vector arrays.
* **Chunking & Splitting (8/10):** Uses `TokenTextSplitter(30, 40, 10, 5000, true)` inside `DatatransformerImpl.java` to chunk ingested PDFs.
* **Vector Database (9/10):** Implemented `MariaDBVectorStore` connected to a secondary, isolated MariaDB database datasource, keeping vector calculations separate from transactional PostgreSQL tables.
* **Retrieval & Pre/Post Retrieval Pipelines (9/10):** Excellent implementation of the advanced `RetrievalAugmentationAdvisor` containing:
  * **Pre-retrieval:** `RewriteQueryTransformer` (query rewriting) and `MultiQueryExpander` (query expansion).
  * **Retrieval:** `VectorStoreDocumentRetriever` with similarity thresholds.
  * **Post-retrieval:** `ConcatenationDocumentJoiner` and `ContextualQueryAugmenter` for dynamic context injection.
* **Metadata & Citation (2/10):** The chunks are saved as raw text. There is no metadata enrichment (e.g., attaching page numbers, author, category, or date) and no citations returned in responses.

#### **What is Missing:**
* **Hybrid Search:** The MariaDB vector database only performs similarity vector searches. It is missing a hybrid keyword search layer (like BM25) to find exact-match terms (e.g., command syntax, SKU IDs).
* **Re-ranking:** Lacks a secondary cross-encoder re-ranking stage to prioritize the retrieved documents before feeding them into the LLM context.
* **Metadata Filtering:** The retriever retrieves documents globally. It lacks metadata filters (e.g., searching only documents created in the last 30 days).

---

## 4. AI Agents

### Score: 4 / 10

* **Tool Selection & Execution (8/10):** The `ChatClient` automatically detects when the prompt needs a tool and executes it in a loop.
* **Multi-step Reasoning (4/10):** Relies on the default LLM reasoning loop. The application lacks agentic loop orchestration (like LangChain Agent executors or custom state machines).
* **Human Approval (0/10):** Missing. The agent executes all tools (like DB insertions or dispatches) immediately without an admin verification stage.
* **Error Recovery (3/10):** If a tool execution throws a Java exception, the LLM loop crashes. There is no agentic retry logic or fallback planning.

#### **What is Missing:**
* **Agent State Machine:** Missing a framework like Spring AI's upcoming state-machine agent wrappers or a custom workflow engine to define states (e.g., `GATHERING_INFO` -> `DB_SEARCH` -> `USER_CONFIRMATION`).

---

## 5. Model Context Protocol (MCP)

### Score: 0 / 10 (Pending)

* **MCP Client & Server:** You have not implemented the Model Context Protocol (MCP). The tools (`EmailTool`, `TicketDatabaseTool`) are registered locally inside the Spring Boot container.

#### **What is Missing:**
* **Decoupling Tools:** In enterprise environments, AI tools should be exposed as independent MCP Servers. The Spring Boot application would act as an MCP Client, calling tools over standard JSON-RPC transport layers, allowing tools to be written in Python/NodeJS and updated independently of the Java monolith.

---

## 6. AI Security

### Score: 3 / 10

* **Guardrails & Content Filtering (6/10):** Configured a `SafeGuardAdvisor(List.of("games"))` to intercept prompts containing forbidden keywords.
* **Input Sanitization & Prompt Injection Prevention (1/10):** The user prompt is injected directly into prompt templates: `.param("concept", q)`. There is no check to detect jailbreaks (like "ignore previous instructions").
* **Tool Validation & Permission Control (2/10):** The agent can execute database modifications (`createTicketTool`) without validating if the calling user has authorization to perform that action on the targeted record.

#### **What is Missing:**
* **PII & Data Masking:** No filter is present to detect and mask personally identifiable information (credit cards, SSNs, passwords) before sending queries to external LLMs.
* **LLM Output Sanitization:** The output is returned directly to the client without verification, leaving the system open to cross-site scripting (XSS) if the LLM output contains malicious scripts.

---

## 7. AI Production Readiness

### Score: 4 / 10

* **Observability (6/10):** Basic logging is enabled. However, there is no tracing of LLM spans (e.g., timing of embeddings vs. vector search vs. LLM generation).
* **Latency (4/10):** Local models have high latency. No token-based rate limits or caching layers are configured.

#### **What is Missing:**
* **Semantic Caching:** If two users ask identical questions, the system queries the LLM twice. Implementing a vector semantic cache saves cost and cuts latency to under 10ms.
* **AI Distributed Tracing:** Standard Java tracing does not track LLM chains. You need integration with OpenTelemetry Semantic Conventions for GenAI (or platforms like Langfuse/Arize Phenix).

---

## 8. AI Design & Architecture

### **Current Strengths:**
1. **Isolated Vector Storage:** Segmenting MariaDB for vectors keeps high-load vector lookups from starving your PostgreSQL transactional connection pool.
2. **Modular ETL Pipeline:** Decoupling loaders (`DataLoaderImpl`) from transformers (`DatatransformerImpl`) matches production-grade ETL patterns.

### **Suggested Design Upgrades:**
```
                                 [SPRING BOOT BACKEND]
                                           │
                         ┌─────────────────┴─────────────────┐
                         ▼                                   ▼
             [Semantic Cache (Redis)]             [Retrieval Advisor]
                         │                                   │
                (Hit: Return 10ms)               (Miss: Query Vector DB)
                         │                                   │
                         ▼                                   ▼
                   [Output Guard]                    [Re-Ranker (Coherence)]
                         │                                   │
                         │                                   ▼
                         └──────────◄ [LLM API] ◄────────────┘
```

---

## 9. Industry Readiness

### **Evaluation Level:** **Mid-Level AI Engineer / Senior Java Backend Developer**

If this project were submitted by an engineer with 4 years of experience, they would be categorized as a **Mid-Level AI Engineer**.

#### **Why:**
* **Backend Integration is Senior-level:** The integration of Spring Boot, isolated data sources, Resilience4j circuit breakers, reactive WebFlux streams, and Spring AI's ETL pipelines is extremely clean, structured, and production-grade.
* **AI Operations (LLMOps) is Junior-level:** The implementation lacks critical production safeguards. In an enterprise system, deploying an LLM endpoint without PII masking, input sanitization, semantic caching, output validation, and cost metrics would fail security audits. The engineer is strong in *wiring* AI libraries, but needs to grow in *protecting and optimizing* them.

---

## 10. Missing Skills Checklist

### **Must Learn (Immediate Priority):**
1. **Structured Outputs:** Enforce strict JSON output formats using Spring AI `BeanOutputConverter`.
2. **GenAI Security Guardrails:** Implement input/output sanitizers (e.g., checking for SQL injections or script injections inside LLM inputs/outputs).
3. **Metadata Filtering:** Add metadata tagging to document chunks during ingest and filter by metadata keys during vector retrieval.

### **Should Learn (Next Step):**
1. **Semantic Caching:** Store LLM prompt/response pairs in Redis using vector similarity searches to avoid duplicate LLM calls.
2. **Re-Ranking:** Implement a re-ranking step (e.g., using a local Cohere or HuggingFace model) to evaluate the relevance of documents retrieved from the vector store before injecting them into the context.

### **Good to Know (Enterprise Level):**
1. **GenAI Tracing (OTel):** Integrate OpenTelemetry to trace prompt chains, embedding latencies, and token usages.
2. **PII Masking Filter:** Write a Spring AI Advisor that automatically runs regex/Named Entity Recognition (NER) to mask sensitive data before calling external LLM providers.

---

## 11. Final Report

* **Overall AI Score:** **54 / 100**
* **Architecture Score:** **65 / 100**
* **Production Score:** **42 / 100**
* **Enterprise Readiness:** ❌ **Not Production Ready (High Security & Cost Risk)**

### **Top 10 Improvements Needed:**
1. **Enforce Structured JSON Outputs** instead of raw string completions.
2. **Implement Input Sanitization** to block prompt injections.
3. **Add PII Masking** prior to calling third-party LLMs.
4. **Implement Semantic Caching** using Redis to reduce costs and latency.
5. **Add Document Metadata Filtering** during vector store querying.
6. **Implement a Re-ranking Stage** to filter retrieved documents.
7. **Integrate OpenTelemetry Tracing** for LLM metrics.
8. **Enforce Token Rate Limits** per user session.
9. **Implement a Fallback Model Strategy** (local model $\rightarrow$ external API).
10. **Add Human-in-the-loop validation** for tools executing writes.

### **Next 5 Projects to Build to Master AI Engineering:**
1. **An Enterprise Document Search Engine (RAG) with Metadata filtering & Re-ranking:** Load thousands of PDFs, enrich them with metadata (date, category, author), and perform hybrid search + re-ranking.
2. **An Autonomous Sales Agent with Human-in-the-loop approval:** An agent that can generate discount codes or modify user accounts, but halts and requests admin approval via a Slack button before committing changes.
3. **A GenAI Gateway API:** A gateway that acts as a proxy for all LLM calls, handling rate-limiting, semantic caching, token cost tracking, and PII masking.
4. **An Event-Driven Agent using Kafka:** An agent that processes incoming support tickets asynchronously from a Kafka queue, calls tools, and writes updates to the database.
5. **A Custom MCP Server for System Administration:** Build an MCP server that registers tools to read logs, check disk usage, and restart local docker containers, connecting it to Claude Desktop or a Spring AI Client.

---

## 🔮 Futuristic Roadmap: "Neo-Stylist" AI Implementation Blueprint

To target and learn the missing AI engineering skills highlighted in this audit, we will build a **GenAI-Powered Smart Stylist & Personal Recommendation System ("Neo-Stylist AI")** integrated directly into your E-Commerce catalog.

### 1. Functional Scope & Architecture Flow
The user inputs their styling details (e.g. Skin Tone, Body Type, Occasion). The backend processes this request through a secure, high-performance, and structured GenAI Pipeline:

```
[Customer Request]
       │
       ▼
 1. [Security Advisor] ────► Intercepts and blocks prompt injections / jailbreaks
       │
       ▼
 2. [Semantic Cache] ──────► Checks Redis; if match found, returns cached 10ms response
       │ (Cache Miss)
       ▼
 3. [Structured LLM] ─────► Parses features and outputs strict JSON recommendation schema
       │
       ▼
 4. [Metadata Filter] ─────► Executes vector search filtered by Color, Category, and Fit
       │
       ▼
 5. [Re-ranker Layer] ─────► Scores items based on stock availability & size matching
       │
       ▼
 6. [Agentic Tools] ──────► Looks up and applies active category discount coupons
       │
       ▼
[Personalized Advice + Curated Outfits Response]
```

---

### 2. Step-by-Step Implementation Roadmap

#### **Step 1: Database & Vector Metadata Enrichment [COMPLETED]**
* **Goal:** Extract styling attributes from the existing `variant_attributes` JSONB column without database schema changes.
* **Tasks:**
  * [x] Update the RAG data loader (`DataLoaderImpl` / `ProductVectorIngestService`) to parse the existing `variant_attributes` JSON map.
  * [x] Map these attributes (e.g., `color`, `fabric`, `fit`) directly as metadata key-value pairs inside Spring AI's `Document` objects during vector indexing.



#### **Step 2: Structured Outputs & JSON Schemas [COMPLETED]**
* **Goal:** Force the LLM to return a clean, machine-readable JSON payload instead of unstructured dialogue.
* **Tasks:**
  * [x] Define a `RecommendationPrescription` Java DTO supporting dynamic `searchCriteria` maps for any category.
  * [x] Implement Spring AI's `BeanOutputConverter<RecommendationPrescription>` to generate formatting instructions and parse the LLM's response automatically.


#### **Step 3: Security & Guardrails (Spring AI Advisors) [COMPLETED]**
* **Goal:** Prevent attackers from exploiting the stylist query endpoint.
* **Tasks:**
  * [x] Write a custom `SecurityGuardAdvisor` extending Spring AI's Advisor chain to inspect query strings.
  * [x] Implement keyword and classification validation steps to block prompt injections.

#### **Step 4: Semantic Caching using Redis [COMPLETED]**
* **Goal:** Reduce LLM token costs and lower average query latency from 3 seconds to 10 milliseconds.
* **Tasks:**
  * [x] Configure Redis to store hashed combinations of inputs (e.g., `WarmSpring_Athletic_Casual`).
  * [x] If a match is found in the cache, bypass the LLM and return the cached style advice instantly.

#### **Step 5: Metadata-Filtered Retrieval & Re-ranking [COMPLETED]**
* **Goal:** Ensure recommended clothes exist in the active catalog and match the stylist's advice.
* **Tasks:**
  * [x] Generate a dynamic metadata `Filter.Expression` (e.g. `color IN ('Navy', 'Black') AND category == 'Apparel'`) using the LLM's structured JSON output.
  * [x] Inject this filter expression into the `SearchRequest` passed to the `MariaDBVectorStore` retriever.
  * [x] Implement a post-retrieval re-ranking method in Java that prioritizes items with higher stock volumes.

#### **Step 6: Coupon Agent Tooling**
* **Goal:** Enable the agent to dynamically provide discount incentives.
* **Tasks:**
  * [ ] Register a `CouponTool` class with `@Tool` annotations, allowing the LLM to search for active codes matching the recommended categories.
  * [ ] If coupons are found, append them to the final response dynamically.

#### **Step 7: Text-Based Styling Recommendations (Face Shape & Body Preferences)**
* **Goal:** Implement text-based personalization matching face shape for eyewear (sunglasses) and body shape/preferences for clothes, before migrating to vision/photo inputs.
* **Tasks:**
  * [x] Update the Vector DB ingestion in `ProductVectorIngestService.java` to extract and index new attributes (e.g. `faceShape` for eyewear, `bodyType` or `fitPreference` for apparel).
  * [x] Define styling rules (e.g. mapping "Round" face shape to "Rectangular/Square" frames) and teach these rules to the LLM system prompt in `AIService.java`.
  * [x] Update the query processing logic to capture user text statements about their body shape (e.g. "athletic", "slim") or face shape (e.g. "oval", "square") and dynamically apply these as metadata filters during vector retrieval.

#### **Step 8: Vision AI Integration (Image Uploads & Photo-based Virtual Try-on)**
* **Goal:** Upgrade the recommendation engine to support image inputs, allowing users to upload a selfie for face shape detection and virtual garments overlays.
* **Tasks:**
  * [ ] Add a file upload API endpoint in `AIController.java` to receive user selfie photos.
  * [ ] Integrate a face shape analyzer (using Google MediaPipe Face Mesh or a lightweight CNN model) to analyze facial proportions and automatically detect the user's face shape (Oval, Round, Square, Heart).
  * [ ] Integrate a Virtual Try-on (VTON) pipeline using a generative diffusion model API (e.g. Stable Diffusion Inpainting / TryOnDiff) that takes the user's photo and the target product image, masks the relevant body area, and overlays the garment/eyewear.

#### **Step 9: Event-Driven Vector Synchronization (High Write Load Scaling) [COMPLETED]**
* **Goal:** Decouple transactional Postgres operations from Vector Store indexing so that catalog updates do not block the thread pool under peak write loads (10,000+ products).
* **Tasks:**
  * [x] Replace synchronous vector writes in `ProductService.java` with an asynchronous event publisher (`ApplicationEventPublisher` or a message queue like RabbitMQ/Kafka).
  * [x] Write an event listener class (`ProductEventListener.java`) that receives catalog update events and runs the embedding/vector ingestion asynchronously in a background thread pool.

#### **Step 10: Hybrid Search Pipeline (Lexical + Semantic Matching) [COMPLETED]**
* **Goal:** Combine vector search (for semantic meaning) with classic lexical search (for exact matches like SKU codes, brand names, and model numbers) to ensure search precision.
* **Tasks:**
  * [x] Integrate a lexical search index (Elasticsearch, OpenSearch, or a Hibernate Search/Lucene index) alongside the MariaDB Vector Store.
  * [x] Implement a hybrid query processor that executes both search paths concurrently.
  * [x] Write a reciprocal rank fusion (RRF) algorithm to combine and score the results from both indexes before returning recommendations.

#### **Step 11: Production-Grade LLMOps, Sanitization & Observability**
* **Goal:** Secure the endpoint from prompt injection, protect user PII, and monitor LLM costs under high production traffic (100k+ users).
* **Tasks:**
  * [x] Implement an input sanitizer filter in the `AIService` advisor chain to detect jailbreaks and block malicious inputs.
  * [x] Add PII masking logic (using regex or NER) to anonymize user data (e.g. email, phone numbers) before sending prompts to external LLMs.
  * [ ] Configure OpenTelemetry semantic conventions for GenAI or integrate **Langfuse** to trace prompt execution, monitor token usage, and track LLM API expenses.

#### **Step 12: Flipkart-Scale Dynamic Schema RAG & Synonym Mapping (Enterprise Scaling)**
* **Goal:** Scale the category search from hardcoded prompts to support 10,000+ dynamic categories and dynamic attributes without exceeding token limits.
* **Tasks:**
  * [ ] Design a schema catalog database in Postgres storing categories, subcategories, and their allowed metadata keys (e.g., star-rating, star-count, material, battery-capacity).
  * [ ] Implement a pre-retrieval schema RAG step that queries the schema catalog database based on the user's query to find the top matching categories.
  * [ ] Dynamically inject the retrieved matching category schemas into the LLM system prompt context rather than hardcoding them, keeping prompts lightweight.
  * [ ] Implement a Synonym Mapping table in the database to resolve user slang and map search criteria queries (e.g. mapping "Apparel" to "Fashion" or "Mobile" to "Electronics") automatically.

---

### 3. Recommended 2026 Production Architecture (ONNX + DJL)

If this system were redesigned from the ground up for maximum accuracy and separation of concerns, it should shift from a monolithic multimodal LLM (like LLaVA) to a highly modular pipeline using Java's DJL (Deep Java Library) and ONNX.

#### **Final Architecture Diagram**
```text
                    Spring Boot
                         │
      ┌──────────────────┼──────────────────┐
      │                  │                  │
      ▼                  ▼                  ▼
 Face Service      Search Service      Chat Service
      │                  │                  │
      ▼                  ▼                  ▼
 MediaPipe         bge-small ONNX      Qwen3
 Face Landmarker     Embeddings          LLM
      │                  │                  │
      ▼                  ▼                  ▼
Face Shape        Qdrant / pgvector    AI Response
      │                  │
      └────────────┬─────┘
                   ▼
         Recommendation Engine
                   │
               PostgreSQL
```

<!-- AI use as router also which model we can select here to process user request -->

                User
                  │
                  ▼
          AI Router (Intent)
                  │
     ┌────────────┼────────────┐
     ▼            ▼            ▼
 Eyewear      Clothing      Gift
 Service       Service      Service
     │            │            │
     └────────────┼────────────┘
                  ▼
           Return Response


#### My recommendation

Don't try to learn every AI framework first. Build your e-commerce project feature by feature.

A practical order would be:

Gift Recommendation (easiest)
AI Product Search (most valuable and widely applicable)
Eyewear Recommendation (computer vision)
Clothing Recommendation (combines vision + LLM)


#### **The Tech Stack**

For your three requirements, I'd recommend the following free/open-source models:

Requirement	Model(s)	Purpose
👓 Eyewear Recommendation	MediaPipe Face Mesh + RetinaFace	Detect face landmarks and identify face shape (round, oval, square, heart, etc.). Then use business rules to recommend frame styles.
	Qwen2.5-VL (optional)	Explain why a particular frame suits the user and answer follow-up questions.
👕 Clothing Recommendation	MediaPipe Pose	Estimate body measurements and body shape.
	OpenCV	Detect approximate skin tone (warm, cool, neutral).
	Qwen 3 8B	Recommend clothing styles and colors based on body type, skin tone, occasion, budget, and your product catalog.
🎁 Gift Recommendation	Qwen 3 8B	Recommend gifts based on age, gender, relationship, occasion, interests, and budget using your product data.
📦 Product Retrieval (for all features)	BGE-M3 Embeddings + Qdrant/pgvector	Retrieve relevant products from your catalog before passing them to the LLM.
My recommended architecture
Eyewear: RetinaFace → MediaPipe Face Mesh → Face Shape Rules → Product Search → Qwen 3 (Explanation)
Clothing: MediaPipe Pose + OpenCV → Product Search → Qwen 3
Gift Suggestions: User Preferences → Product Search (Vector DB + Filters) → Qwen 3

--------------------------------------------


This stack provides a clean separation of responsibilities: Computer vision for images, Embedding models for semantic search, and an LLM exclusively for reasoning and chat.

| Purpose | Model | Java Friendly | Recommendation |
| :--- | :--- | :---: | :--- |
| **Face landmarks** | MediaPipe Face Landmarker (.task / ONNX) | ✅ | ⭐⭐⭐⭐⭐ |
| **Face detection** | RetinaFace (ONNX) | ✅ | ⭐⭐⭐⭐⭐ |
| **Text embeddings** | bge-small-en-v1.5 (ONNX) | ✅ | ⭐⭐⭐⭐⭐ |
| **Reranking (optional)** | bge-reranker-base | ✅ | ⭐⭐⭐⭐ |
| **LLM** | Qwen 3 Instruct (via Ollama or vLLM) | ✅ | ⭐⭐⭐⭐⭐ |
| **Vector database** | Qdrant or pgvector | ✅ | ⭐⭐⭐⭐⭐ |

#### **Model Downloads & Implementation**
Since this is a Spring Boot + Java AI e-commerce application, standardize on **ONNX Runtime + DJL (Deep Java Library)** to keep everything in Java while allowing plug-and-play models.

**1. Face Landmark Model:**
*   Use the official `MediaPipe Face Landmarker` (.task bundle).
*   It outputs 478 facial landmarks, blendshapes, and a head pose. 
*   **Pipeline Improvement:** Use `RetinaFace (ONNX)` to detect and align the face *before* passing it to MediaPipe to extract the landmarks. Then use Java code to compute Face shape, width, length, and jaw angle.

**2. Embedding Model (RAG & Search):**
*   Use `Qdrant/bge-small-en-v1.5-onnx-Q`.
*   It's a ~67 MB quantized ONNX model that is extremely fast on CPUs and excellent for Java applications.
*   For higher accuracy (with a larger size footprint), upgrade to `Qdrant/bge-large-en-v1.5-onnx`.

**3. LLM (Reasoning & Chat):**
*   Use `Qwen3-4B-Instruct` or `Qwen3-8B-Instruct` from the Qwen Hugging Face organization.
*   Run them locally with Ollama or vLLM and call them from Spring Boot to explain recommendations and compare products.

**4. Vector Database:**
*   Migrate to **Qdrant** for high-performance vector search, or stick with **pgvector** to keep deployments simple within the existing PostgreSQL infrastructure.

**5. Required Java Libraries (pom.xml):**
```xml
<!-- ONNX Runtime -->
<dependency>
    <groupId>com.microsoft.onnxruntime</groupId>
    <artifactId>onnxruntime</artifactId>
    <version>1.22.0</version>
</dependency>

<!-- DJL (Deep Java Library) API -->
<dependency>
    <groupId>ai.djl</groupId>
    <artifactId>api</artifactId>
    <version>0.34.0</version>
</dependency>

<!-- DJL ONNX Engine -->
<dependency>
    <groupId>ai.djl.onnxruntime</groupId>
    <artifactId>onnxruntime-engine</artifactId>
    <version>0.34.0</version>
</dependency>
```