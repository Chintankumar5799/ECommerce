# AI & Helpdesk Module: Exhaustive Code Walkthrough & System Design Guide

This guide provides an exhaustive, method-by-method analysis of the AI Assist and Helpdesk system integration in the E-Commerce backend. For every single class and method, we document:
1. **Why it is needed** (Core purpose & architectural role)
2. **What happens if it is not present** (Errors, security risks, system failures)
3. **What do we write inside it** (Step-by-step logic and code flow)

---

## Table of Contents
1. [com.ecommerce.demo.ai.ChatController](#chatcontroller)
2. [com.ecommerce.demo.ai.ChatService](#chatservice)
3. [com.ecommerce.demo.ai.DataLoaderImpl](#dataloaderimpl)
4. [com.ecommerce.demo.helpdesk.AIController](#aicontroller)
5. [com.ecommerce.demo.helpdesk.AIService](#aiservice)
6. [com.ecommerce.demo.helpdesk.TicketService](#ticketservice)
7. [com.ecommerce.demo.helpdesk.TicketDatabaseTool](#ticketdatabasetool)
8. [com.ecommerce.demo.helpdesk.EmailTool](#emailtool)

---

## 1. ChatController.java

Exposes administrative and direct RAG assistant endpoints under `/api/AI`.

### 1.1 Constructor
* **Signature:**
  ```java
  public ChatController(ChatService chatService, DataLoaderImpl dataLoaderImpl)
  ```
* **Why is it needed?**
  Injects services for executing AI chats and parsing data loader assets.
* **What happens if it is not present?**
  Compilation failure.
* **What do we write inside it?**
  Standard constructor field mappings.

### 1.2 `chatBox`
* **Signature:**
  ```java
  @GetMapping("/chatBox")
  public ResponseEntity<String> chatBox(@RequestParam(value = "q", required = true) String q,
          @RequestHeader("userId") String userId)
  ```
* **Why is it needed?**
  Exposes `GET /api/AI/chatBox` to execute queries using RAG context retrieval and session history tracking.
* **What happens if it is not present?**
  Users cannot interact with the RAG search assistant.
* **What do we write inside it?**
  1. Call service: `chatService.chatBox(q, userId);`.
  2. Return the text response inside `ResponseEntity.ok`.

### 1.3 `streamingChatBox`
* **Signature:**
  ```java
  @GetMapping("/streamingChatBox")
  public ResponseEntity<Flux<String>> streamingChatBox(@RequestParam(value = "q", required = true) String q)
  ```
* **Why is it needed?**
  Exposes `GET /api/AI/streamingChatBox` returning a reactive `Flux<String>`. This streams the AI response token-by-token, improving user experience by showing text immediately.
* **What happens if it is not present?**
  Users must wait for the entire response to generate before seeing any text, increasing perceived latency.
* **What do we write inside it?**
  1. Call streaming service: `chatService.streamingChatBox(q);`.
  2. Return the `Flux<String>` response inside `ResponseEntity.ok`.

### 1.4 `saveData`
* **Signature:**
  ```java
  @GetMapping("/saveData")
  public ResponseEntity<String> streamingChatBox()
  ```
* **Why is it needed?**
  Exposes an endpoint to programmatically ingest static database items into vector store embeddings.
* **What happens if it is not present?**
  We cannot programmatically load raw string files into vector store.
* **What do we write inside it?**
  1. Pull static dataset arrays: `Helper.getData()`.
  2. Ingest: `chatService.saveData(...)`.
  3. Return `"Data Saved"`.

### 1.5 `getResponse`
* **Signature:**
  ```java
  @GetMapping("/getResponse")
  public ResponseEntity<String> getResponse(String q)
  ```
* **Why is it needed?**
  Exposes a testing endpoint to run query transformations and expansions against the vector database.
* **What happens if it is not present?**
  We cannot run transformed prompt queries.
* **What do we write inside it?**
  Call service: `chatService.getResponse(q)` and return.

### 1.6 `getJsonDataLoader`
* **Signature:**
  ```java
  @GetMapping("/jsonDataLoader")
  public String getJsonDataLoader()
  ```
* **Why is it needed?**
  Ingests product details or commands from local JSON resources into the vector store.
* **What happens if it is not present?**
  Ingesting JSON resources requires manual script imports.
* **What do we write inside it?**
  1. Trigger parser: `dataLoaderImpl.loadDocumentsFromJson();`.
  2. Return `"Json data is loaded"`.

### 1.7 `getPdfDataLoader`
* **Signature:**
  ```java
  @GetMapping("/pdfDataLoader")
  public String getPdfDataLoader()
  ```
* **Why is it needed?**
  Ingests documents from local PDF resources into the vector store.
* **What happens if it is not present?**
  Ingesting PDF assets requires manual script imports.
* **What do we write inside it?**
  1. Call PDF parser: `dataLoaderImpl.loadDocumentsFromPdf();`.
  2. Return `"Pdf data is loaded"`.

### 1.8 `chatTool`
* **Signature:**
  ```java
  @GetMapping("/chatTool")
  public ResponseEntity<String> chatTool(@RequestParam(value = "q", required = true) String q)
  ```
* **Why is it needed?**
  Testing endpoint for simple system date/time tool binding.
* **What happens if it is not present?**
  Cannot verify date/time function binding behavior.
* **What do we write inside it?**
  Call service: `chatService.chatTool(q)` and return response.

---

## 2. ChatService.java

Service class containing advanced RAG pipeline integrations.

### 2.1 Constructor
* **Signature:**
  ```java
  public ChatService(ChatClient chatClient, VectorStore vectorStore, SimpleDateTimeTool simpleDateTimeTool)
  ```
* **Why is it needed?**
  Injects the Spring AI `ChatClient` builder, the target `VectorStore`, and custom function tools.
* **What happens if it is not present?**
  Compilation failure.
* **What do we write inside it?**
  Initialize service dependencies.

### 2.2 `chatBox`
* **Signature:**
  ```java
  public String chatBox(String q, String userId)
  ```
* **Why is it needed?**
  **RAG Integration Method:**
  Retrieves relevant context from the vector store based on semantic search similarity, combines it with the user query, and feeds it to the LLM model to generate an accurate response. It uses a `RetrievalAugmentationAdvisor` to handle query augmentation.
* **What happens if it is not present?**
  RAG-based queries cannot be executed.
* **What do we write inside it?**
  1. Build a `RetrievalAugmentationAdvisor`:
     - Configure a `VectorStoreDocumentRetriever` with the `vectorStore`, setting retrieval limits (`topK(3)`) and similarity thresholds (`0.5`).
     - Configure a `ContextualQueryAugmenter` to insert retrieved context.
  2. Execute the prompt through `chatClient`:
     - Bind the advisor.
     - Set the prompt user message and substitute parameters: `user.text(userMessage).param("concept", q)`.
     - Trigger and retrieve response content: `call().content()`.

### 2.3 `streamingChatBox`
* **Signature:**
  ```java
  public Flux<String> streamingChatBox(String q)
  ```
* **Why is it needed?**
  Builds the prompt and returns a reactive token stream (`Flux<String>`) for real-time response rendering.
* **What happens if it is not present?**
  Streaming API support is disabled.
* **What do we write inside it?**
  1. Configure `chatClient` prompt with system and user messages.
  2. Call `.stream().content()` to retrieve a reactive stream.

### 2.4 `saveData`
* **Signature:**
  ```java
  public String saveData(List<String> list)
  ```
* **Why is it needed?**
  Converts text arrays into vector embeddings and saves them in the vector store.
* **What happens if it is not present?**
  Text chunks cannot be vectorized.
* **What do we write inside it?**
  1. Map string entries to `Document` objects: `list.stream().map(Document::new).toList()`.
  2. Add to database: `this.vectorStore.add(documentList);`.
  3. Return `"Data successfully saved."`.
  4. Catch exceptions (e.g. database constraints) and return a fallback message.

### 2.5 `getResponse`
* **Signature:**
  ```java
  public String getResponse(String userQuery)
  ```
* **Why is it needed?**
  **Advanced Query Pipeline (RAG):**
  Uses the complete RAG pipeline:
  1. **Pre-Retrieval:** Query rewriting (`RewriteQueryTransformer`) and query expansion (`MultiQueryExpander`) to optimize user search terms.
  2. **Retrieval:** Semantic search against the vector store.
  3. **Post-Retrieval:** Merges documents (`ConcatenationDocumentJoiner`) and appends context to the prompt (`ContextualQueryAugmenter`).
* **What happens if it is not present?**
  Search optimization is unavailable, resulting in less accurate LLM responses.
* **What do we write inside it?**
  1. Build a `RetrievalAugmentationAdvisor` configuring:
     - Query transformers and query expanders.
     - Document retriever with similarity threshold limits.
     - Document joiner and contextual query augmenter.
  2. Execute the client prompt passing the advisor, returning the generated text content.

### 2.6 `chatTool`
* **Signature:**
  ```java
  public String chatTool(String q)
  ```
* **Why is it needed?**
  Binds a date/time utility tool to the client prompt, enabling the model to retrieve current times.
* **What happens if it is not present?**
  The model cannot resolve time-sensitive questions.
* **What do we write inside it?**
  Bind the tool: `chatClient.prompt().tools(new SimpleDateTimeTool()).user(q).call().content()`.

---

## 3. DataLoaderImpl.java

Handles parsing external file structures into Spring AI `Document` chunks.

### 3.1 `loadDocumentsFromJson`
* **Signature:**
  ```java
  @Override
  public List<Document> loadDocumentsFromJson()
  ```
* **Why is it needed?**
  Loads JSON resource documents, parses them, and formats them for ingest.
* **What happens if it is not present?**
  JSON asset loading must be handled manually.
* **What do we write inside it?**
  1. Instantiate `JsonReader(jsonResource)`.
  2. Read and return list representation: `jsonReader.read()`.

### 3.2 `loadDocumentsFromPdf`
* **Signature:**
  ```java
  @Override
  public List<Document> loadDocumentsFromPdf()
  ```
* **Why is it needed?**
  Parses PDF document pages into clean text, splits them into semantic chunks using a document transformer (`DatatransformerImpl`), and saves the vector embeddings in the vector store.
* **What happens if it is not present?**
  PDF loading and vector database updates are unavailable.
* **What do we write inside it?**
  1. Instantiate `PagePdfDocumentReader` specifying margin settings and page chunk limits.
  2. Run chunk transformer: `datatransformerImpl.transform(pdfReader.read())`.
  3. Ingest: `this.vectorStore.add(transformedDocument);`.
  4. Return the list.

---

## 4. AIController.java

Exposes support agent assistant routes under `/api/AI/helpdesk`.

### 4.1 `getResponse`
* **Signature:**
  ```java
  @PostMapping("/v1/call")
  public ResponseEntity<String> getResponse(@RequestBody String query,
          @RequestHeader("ConversationId") String conversationId)
  ```
* **Why is it needed?**
  Exposes the helpdesk chatbot endpoint. It accepts user queries and conversation IDs to maintain context.
* **What happens if it is not present?**
  Users cannot talk to the support chatbot.
* **What do we write inside it?**
  Call service: `service.getResponseFromAssistant(query, conversationId)` and return.

### 4.2 `streamResponse`
* **Signature:**
  ```java
  @PostMapping("/v1/stream")
  public Flux<String> streamResponse(@RequestBody String query,
          @RequestHeader("ConversationId") String conversationId)
  ```
* **Why is it needed?**
  Exposes the streaming support assistant endpoint, returning a reactive stream.
* **What happens if it is not present?**
  Streaming support chatbot responses are disabled.
* **What do we write inside it?**
  Call streaming service: `this.service.streamResponseFromAssistant(query, conversationId);` and return.

---

## 5. AIService.java

Core support assistant logic coordinating tools, prompt resources, and circuit breakers.

### 5.1 `getResponseFromAssistant`
* **Signature:**
  ```java
  @CircuitBreaker(name = "ollamaService", fallbackMethod = "fallbackResponse")
  public String getResponseFromAssistant(String query, String conversationId)
  ```
* **Why is it needed?**
  **Resilience Circuit Breaker Pattern:**
  We build the assistant client binding custom database and email tools, the system prompt, the user search query, and the conversation ID.
  If the LLM service (Ollama/OpenAI) fails or goes offline, the `@CircuitBreaker` annotation intercepts the failures. Once the failure rate crosses a defined threshold, it trips the circuit, immediately routing requests to `fallbackResponse` to prevent application thread starvation.
* **What happens if it is not present?**
  If the LLM service goes offline, requests will block and time out, potentially exhausting backend server resources.
* **What do we write inside it?**
  Configure and call `chatClient`:
  - Bind conversation ID: `.advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID, conversationId))`.
  - Bind tools: `.tools(ticketDatabaseTool, emailTool)`.
  - Bind system prompt and user query.
  - Return output: `.call().content()`.

### 5.2 `fallbackResponse`
* **Signature:**
  ```java
  private String fallbackResponse(String query, String conversationId, Throwable t)
  ```
* **Why is it needed?**
  Provides a fallback response when the LLM service is offline or failing.
* **What happens if it is not present?**
  The exception bubbles up, returning an HTTP 500 error to the client.
* **What do we write inside it?**
  Log the error details and return: `"Ollama response failed"`.

### 5.3 `streamResponseFromAssistant`
* **Signature:**
  ```java
  public Flux<String> streamResponseFromAssistant(String query, String conversationId)
  ```
* **Why is it needed?**
  Streams the support chatbot response.
* **What happens if it is not present?**
  Streaming is unavailable for support chat.
* **What do we write inside it?**
  Bind conversation ID, database and email tools, system prompt, and return the stream.

---

## 6. TicketService.java

Exposes support ticket management logic.

### 6.1 `createTicket`
* **Signature:**
  ```java
  @Retryable(maxAttempts = 3, backoff = @Backoff(delay = 1000))
  public Ticket createTicket(Ticket ticket)
  ```
* **Why is it needed?**
  Saves a support ticket. It uses `@Retryable` to retry the database write if transient connection errors occur.
* **What happens if it is not present?**
  We cannot save support tickets.
* **What do we write inside it?**
  Reset entity ID to null (ensuring an INSERT occurs rather than an UPDATE) and call `ticketRepository.save(ticket)`.

### 6.2 `updateTicket`
* **Signature:**
  ```java
  @Transactional
  public Ticket updateTicket(Ticket ticket)
  ```
* **Why is it needed?**
  Updates an existing ticket in the database.
* **What happens if it is not present?**
  We cannot update tickets.
* **What do we write inside it?**
  Call `ticketRepository.save(ticket)` and return the updated entity.

### 6.3 `getTicket`, `getTicketByUserName`, `getTicketByEmailId`
* **Why are they needed?**
  Retrieve tickets from the database by ID or email.
* **What do we write inside them?**
  Query the repository and return the matching ticket entity.

---

## 7. TicketDatabaseTool.java

Exposes support ticket database operations to the LLM model using annotations.

### 7.1 `createTicketTool`
* **Signature:**
  ```java
  @Tool(description = "Create a new support ticket in the database")
  public Ticket createTicketTool(
          @ToolParam(description = "Short summary of the issue") String summary,
          @ToolParam(description = "Detailed description") String description,
          @ToolParam(description = "Issue category: technical/account/hardware/software") String category,
          @ToolParam(description = "Priority: P1 for urgent, P2 for high, P3 for low") String priority,
          @ToolParam(description = "User email address") String email)
  ```
* **Why is it needed?**
  **Spring AI Function Calling / Tool Binding:**
  Annotating this method with `@Tool` registers it with the Spring AI framework. If a user asks the chatbot to "Create a ticket for my broken checkout page", the LLM parses the user query, determines it needs to call this tool, extracts the arguments (summary, description, email, priority), and returns them as a tool call request. The backend then executes this method.
* **What happens if it is not present?**
  The AI chatbot cannot programmatically create support tickets.
* **What do we write inside it?**
  1. Instantiate a new `Ticket` entity.
  2. Populate fields from the arguments.
  3. Parse and set priority.
  4. Set status to `Status.OPEN`.
  5. Save via service: `ticketService.createTicket(ticket)`.

### 7.2 `getTicketByUserName`
* **Signature:**
  ```java
  @Tool(description = "This tool helps to get ticket by username.")
  public Ticket getTicketByUserName(@ToolParam(description = "username whoose ticket is required") String emailId)
  ```
* **Why is it needed?**
  Allows the chatbot to look up a user's ticket status.
* **What happens if it is not present?**
  The chatbot cannot answer user questions about their ticket status.
* **What do we write inside it?**
  Call the service to fetch the ticket by email and return it.

### 7.3 `updateTicket`
* **Signature:**
  ```java
  @Tool(description = "This tool helps to update ticket.")
  public Ticket updateTicket(@ToolParam(description = "new ticket details with ticket id.") Ticket ticket)
  ```
* **Why is it needed?**
  Allows the chatbot to update support tickets.
* **What happens if it is not present?**
  The chatbot cannot modify or update tickets.
* **What do we write inside it?**
  Call `ticketService.updateTicket(ticket)` and return the updated entity.

---

## 8. EmailTool.java

Exposes support email dispatch functions to the LLM model.

### 8.1 `sendEmailToSupportTeam`
* **Signature:**
  ```java
  @Tool(description = "This tool helps to send email to suppost team regarding new ticket.")
  @Async
  public void sendEmailToSupportTeam(
          @ToolParam(description = "Email id associated with ticker for contact information") String email,
          @ToolParam(description = "Short description of ticket summary.") String message)
  ```
* **Why is it needed?**
  Registers the email tool with the LLM. It is annotated with `@Async` so that email sending runs in a separate thread pool, preventing it from blocking the chatbot execution thread.
* **What happens if it is not present?**
  The chatbot cannot notify the support team about new tickets.
* **What do we write inside it?**
  (Placeholder method, executes email sending logic in production).
