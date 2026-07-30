# E-Commerce Architecture & AI Implementation Roadmap

**Author:** Staff Software Architect
**Date:** July 2026
**Target System:** Spring Boot E-Commerce Monolith + AI Infrastructure

---

## 1. Current Architecture Diagram

```mermaid
graph TD
    Client[Web / Mobile Client] -->|HTTP / REST| API_Gateway[Spring Boot Dispatcher]

    subgraph Spring Boot Monolith
        API_Gateway --> Auth[Auth Module - JWT]
        API_Gateway --> Category[Category Module]
        API_Gateway --> Product[Product Module]
        API_Gateway --> Order[Order Module]
        API_Gateway --> Cart[Cart Module]
        API_Gateway --> Payment[Payment Module]
        API_Gateway --> Helpdesk[Helpdesk / AI Module]
    end

    Auth --> PrimaryDB[(PostgreSQL/MariaDB Transactional)]
    Category --> PrimaryDB
    Product --> PrimaryDB
    Order --> PrimaryDB
    Cart --> PrimaryDB
    Payment --> PrimaryDB
    
    Helpdesk --> SpringAI[Spring AI]
    SpringAI --> LLM[Local Ollama / Vision]
    SpringAI --> VectorDB[(MariaDB Vector Store)]
```

## 2. Design Pattern Being Used
The application primarily follows the **Monolithic Layered Architecture** pattern combined with **Domain-Driven Design (DDD)** folder structures (packaging by feature rather than layer). 
- **Controller-Service-Repository Pattern:** Standard Spring Boot layered pattern.
- **DTO Pattern:** Data transfer objects isolate internal entities from API exposure.
- **Agentic/RAG Pattern (AI):** Uses a Retrieval-Augmented Generation pipeline (ETL Data Loader -> Vector Store -> ChatClient).
- **Circuit Breaker Pattern:** Uses Resilience4j to protect external LLM calls.

## 3. Module Responsibilities
*   **auth:** Handles JWT generation, User entity, Roles, and Spring Security filters.
*   **category:** Manages Product taxonomy (Category -> SubCategory) and Product definitions.
*   **product (within category):** Manages `Product`, `ProductVariants`, `Images`, stock, and prices.
*   **cart:** Manages temporary user shopping sessions before checkout.
*   **order:** Handles order lifecycle, line items, and fulfillment status.
*   **payment:** Integrates with payment gateways for transaction processing.
*   **helpdesk:** Originally for support tickets, now heavily overloaded as the AI Command Center.

## 4. AI Module Responsibilities
Currently housed entirely within `helpdesk` (and `ai`), the AI layer handles:
1.  **ETL Ingestion (`ProductVectorIngestService`):** Flattens `ProductVariants` JSONB attributes into `Document` objects and saves them to the Vector Store.
2.  **Multimodal RAG (`AIService`):** Analyzes images (via LLaVA), extracts intent, translates rules, and performs strict/soft metadata filtering.
3.  **Agentic Tooling:** Connects LLMs to Java methods (e.g. `TicketDatabaseTool`, `EmailTool`).
4.  **Guardrails (`SecurityGuardAdvisor`):** Intercepts prompt injections.

## 5. Product Architecture
The Product catalog is heavily normalized but utilizes JSONB for dynamic attributes:
*   `Category` (e.g. Fashion)
    *   `SubCategory` (e.g. Eyewear)
        *   `Product` (Global specs, base price)
            *   `ProductVariants` (Dynamic `variant_attributes` like Size, Color, Shape)
            *   `Images`

## 6. Database Design
*   **Relational Engine:** Standard SQL relational tables for transactional consistency (ACID).
*   **NoSQL-Hybrid:** Extensive use of `@JdbcTypeCode(SqlTypes.JSON)` for `jsonAttributes` and `variantAttributes`.
*   **Vector Engine:** MariaDB `vector_store` table used for high-dimensional semantic search.

## 7. Strengths
> [!TIP]
> - **JSONB Utilization:** Storing variants as JSON allows dynamic catalogs (Electronics vs Clothing) without endless schema migrations.
> - **Isolated Vector Store:** Keeping vectors out of transactional tables prevents heavy analytical queries from starving the checkout pool.
> - **Spring AI Abstraction:** Decoupling via `ChatClient` and `EmbeddingModel` makes hot-swapping LLMs (e.g., Ollama to OpenAI) trivial.

## 8. Weaknesses
> [!WARNING]
> - **Helpdesk Overload:** The AI logic is crammed into the `helpdesk` package. It violates the Single Responsibility Principle.
> - **Synchronous ETL:** Ingesting vectors blocks threads. If 1,000 products update, the system will lag.
> - **LLM Vision Limitations:** Relying on small local models (LLaVA) for vision OCR is currently causing misclassifications (e.g., misreading "Oval" as "Round").
> - **Dirty Data / Case Sensitivity:** Hard metadata filters fail due to inconsistent data entry (`rectangular` vs `Rectangular`).

## 9. Scalability Issues
- **Vector Search on CPU:** If the catalog scales beyond 100k items, Postgres/MariaDB vector extensions on standard hardware will become a bottleneck compared to dedicated engines like Qdrant.
- **Stateful LLM Memory:** Using `InMemoryChatMemoryRepository` will cause memory leaks at scale and fail in multi-instance deployments (requires Redis).

## 10. Technical Debt
- **Type Safety in Filters:** Building filters dynamically from strings (`list.get(i).toString()`) is brittle.
- **Hardcoded Prompts:** Business logic rules (e.g., "Round face equals Square glasses") are hardcoded into Java strings.

## 11. Refactoring Opportunities
1.  **Extract AI Module:** Move `AIService` and `ProductVectorIngestService` out of `helpdesk` into a dedicated `ai-recommendation` domain module.
2.  **Event-Driven Ingestion:** Refactor `ProductVectorIngestService` to listen to Spring `@EventListener` or Kafka topics so product updates happen asynchronously.
3.  **Data Normalization Layer:** Add a `@PrePersist` hook on `ProductVariants` to enforce lowercase keys and standardized values to prevent metadata filtering failures.

---

## 12. Preparedness for Advanced AI Features

| Feature | Readiness | Architect Notes |
| :--- | :--- | :--- |
| **Semantic Product Search** | **Ready** | Architecture is perfectly poised. Requires tuning `similarityThreshold` and cleaning up DB metadata. |
| **Recommendation Engine** | **Ready** | Infrastructure exists. Needs a caching layer (Redis) to ensure latency drops below 20ms. |
| **Face Recognition** | **Blocked** | Spring AI + LLaVA cannot do high-accuracy facial landmarks. Requires migration to DJL + ONNX (MediaPipe). |
| **Image Search (Visual Sim)** | **Partial** | Needs a dedicated CLIP embedding model (`clip-ViT-B-32`) to embed product images into the Vector Store alongside text. |

---

## 13. Gap Analysis & Implementation Roadmap

> [!IMPORTANT]
> The current system is a strong prototype but lacks the modular CV (Computer Vision) pipeline required for production-grade Face Recognition and Image Search.

### **Phase 1: Architecture Restructuring & Data Cleanup (Weeks 1-2)**
*   **Action:** Migrate `AIService` and `VectorIngest` out of `helpdesk`.
*   **Action:** Implement a data-cleaning interceptor to standardize `variantAttributes` casing in the Database.
*   **Action:** Migrate `InMemoryChatMemoryRepository` to Redis.

### **Phase 2: The DJL + ONNX Migration (Weeks 3-4)**
*   **Goal:** Replace the inaccurate multimodal LLaVA endpoint with a deterministic Computer Vision pipeline.
*   **Action:** Add DJL (Deep Java Library) and ONNX dependencies.
*   **Action:** Implement `RetinaFace` (Face Detection) and `MediaPipe Face Landmarker` (478 points).
*   **Action:** Write Java algorithms to calculate jaw-width and face length mathematically rather than relying on LLM guesses.

### **Phase 3: Hybrid Search & Visual Search (Weeks 5-6)**
*   **Goal:** Allow users to upload a photo of a shirt and find visually similar items.
*   **Action:** Add a CLIP model (via DJL) to generate embeddings for all `Images` in the catalog.
*   **Action:** Update the Vector Store to hold both text embeddings (`bge-small`) and image embeddings (`CLIP`).
*   **Action:** Implement a Reciprocal Rank Fusion (RRF) search merging metadata strict-filters with semantic scores.

### Open Questions for the Reviewer:
1. Do we want to proceed immediately with moving the AI code out of the `helpdesk` module to clean up the architecture?
2. Are you ready to add the DJL + ONNX dependencies to the `pom.xml` to begin the Phase 2 MediaPipe integration?



-----------------------------------------------------------------------

AI Eyewear Recommendation Architecture Blueprint (ONNX + DJL)
Architect's Evaluation
Verdict: BEST (Industry Standard) Your proposed architecture is the absolute best approach for enterprise Java AI systems. Moving away from a monolithic multimodal LLM (LLaVA) toward a deterministic, native-Java ONNX Computer Vision pipeline guarantees sub-second latency, eliminates LLM hallucinations, and drastically reduces server costs.

Below is the comprehensive Staff-Level architectural breakdown and roadmap based on your requirements.

Step 1: Architecture Report (Current State)
Existing Modules
auth, category, product, order, cart, payment (Standard DDD).
helpdesk (Currently overloaded as the AI monolithic handler).
Current AI Implementation
Relies heavily on Spring AI + LLaVA for multimodal reasoning (vision + text).
Hallucinates face shapes due to small model vision capabilities.
Current Database Schema
Product Model: Highly normalized relationships (Category -> SubCategory -> Product -> ProductVariants).
Metadata Storage: Uses @JdbcTypeCode(SqlTypes.JSON) for variantAttributes.
Vector Storage: MariaDB vector_store table.
Existing Recommendation Logic: RAG pipeline inside AIService applying strict SQL filters over vector similarity.
Step 2: Required Modifications (Impact Analysis)
New Modules & Services
ai.vision module: Handles ONNX Runtime inference (Face detection & Landmarking).
ai.search module: Handles embedding generation and Vector DB queries.
ai.reasoning module: Handles Spring AI ChatClient LLM explanations.
New Controllers
VisionRecommendationController.java: Handles multipart image uploads.
New DTOs
FaceMetricsDTO.java: Holds calculated width, height, and jaw angle.
FaceShape.java (Enum): OVAL, ROUND, SQUARE, RECTANGLE, DIAMOND, HEART.
New Configurations
OnnxConfig.java: DJL and ONNX engine initialization and model pathing.
Required Dependencies
onnxruntime (Microsoft)
ai.djl.api and ai.djl.onnxruntime-engine
Face Landmark .onnx models placed in src/main/resources/models/.
Step 3: Database Design Strategy (A vs B vs C vs D)
Recommendation: D. Hybrid Architecture (Vector + Dynamic SQL)

Why?

Generic Product Attributes (B): Your current use of jsonAttributes (JSONB) is perfect for storing category-specific data (e.g. RAM for laptops, FrameShape for eyewear) without altering the schema.
Vector Search (C): Embeddings allow for semantic "fuzzy" matching (e.g. matching "summer shades" to sunglasses).
The Hybrid Power: Vector search alone can't do exact filtering (e.g. Size = L, Price < 500). By combining JSONB exact-match filtering with Vector semantic search, you achieve a system that guarantees exact constraints while ranking by semantic relevance.
(Note on Option A: Store recommendation rules in code (Strategy Pattern) rather than the DB. DB rules are too rigid for AI).
Step 4: Product Model Review
Verdict: EXCELLENT (Fully Scalable)

Your current Product and ProductVariants models are already equipped to support Eyewear, Laptops, Furniture, and Makeup without changing the schema. Because you utilized @JdbcTypeCode(SqlTypes.JSON) for attributes, your database acts as a hybrid SQL/NoSQL store.

A Laptop will have {"RAM": "16GB", "Processor": "i7"}
Eyewear will have {"shape": "Rectangle", "color": "Black"} This is known as the Entity-Attribute-Value (EAV) Alternative pattern, and it is the industry standard for multi-category e-commerce architectures. No redesign needed.
Step 5: AI Architecture Review
Verdict: REQUIRES REDESIGN

Your current AI architecture is a Monolithic LLM Endpoint. Trying to force an LLM to do math (facial proportions) and image recognition scales poorly. It cannot support future additions like Skin Analysis without hallucinating.

The Redesign: A Pipelined Architecture

Vision Pipeline (Deterministic): User uploads photo -> ONNX RetinaFace (Crop Face) -> ONNX MediaPipe (478 Landmarks) -> Java Math Algorithm (Calculates cheekbone width vs face length) -> Returns deterministic FaceShape.OVAL.
Search Pipeline (Hybrid RAG): Java Rule Engine maps OVAL -> Square Frames. System queries Vector DB for category=Eyewear AND shape=Square.
Reasoning Pipeline (LLM): The retrieved products and the detected face shape are sent to the LLM (Qwen/Mistral) only to generate the human-readable explanation: "I recommend the Titan glasses because their square frames balance your oval face."
Step 6: The Implementation Roadmap
Phase 1: Project Cleanup & Decoupling
Extract AIService out of the helpdesk module.
Create the core ai module with vision, search, and reasoning sub-packages.
Phase 2: Database Standardization
Implement data sanitization on the jsonAttributes to ensure metadata filters don't fail due to case sensitivity (Rectangle vs rectangular).
Phase 3: DJL & ONNX Integration
Add Maven dependencies for ONNX and DJL.
Write ModelLoader.java to load models into memory efficiently on application startup.
Phase 4: Face Landmark Detection
Integrate the RetinaFace .onnx model to detect and crop the face.
Integrate the MediaPipe .onnx model to extract the 478 3D landmarks.
Phase 5: Face Shape Classification (Mathematical)
Write the FaceAnalyzer.java utility to mathematically calculate the distances between jaw, cheekbone, and chin landmarks to definitively classify the 6 face shapes.
Phase 6: Recommendation Engine (Rule Engine)
Write a Strategy Pattern rule engine that maps Face Shapes to Frame Shapes (and later, Skin Tones to Makeup palettes).
Phase 7: Product Search (Vector + Metadata)
Wire the output of the Recommendation Engine into the MariaDBVectorStore to execute the hybrid search.
Phase 8: Spring AI Integration (The Explainer)
Feed the search results to the ChatClient to generate the final personalized explanation.
Phase 9: Controller & API Layer
Expose the /api/v1/recommendation/vision endpoint.
Phase 10: Testing & Validation
Unit test mathematical face bounds; integration test the ONNX pipeline latency.
User Review Required
IMPORTANT

Please review this architectural roadmap. If you approve of this approach, let me know, and we will begin executing Phase 1: Project Cleanup & Decoupling step-by-step. I will not write any code until you confirm!

