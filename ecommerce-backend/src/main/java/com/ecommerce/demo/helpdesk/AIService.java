package com.ecommerce.demo.helpdesk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
// import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.Resource;
// import org.springframework.retry.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Service;

import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductVariantsRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class AIService {

        private final ChatClient chatClient;
        private final TicketDatabaseTool ticketDatabaseTool;
        private final EmailTool emailTool;
        private final VectorStore vectorStore;
        private final ProductVariantsRepository variantsRepository;

        private final static Logger log = LoggerFactory.getLogger(AIService.class);

        public AIService(ChatClient chatClient, TicketDatabaseTool ticketDatabaseTool, EmailTool emailTool,
                        VectorStore vectorStore, ProductVariantsRepository productVariantsRepository) {
                this.chatClient = chatClient;
                this.ticketDatabaseTool = ticketDatabaseTool;
                this.emailTool = emailTool;
                this.vectorStore = vectorStore;
                this.variantsRepository = productVariantsRepository;
        }

        @Value("classpath:/helpdesk-system.st")
        private Resource systemPromptResource;

        @CircuitBreaker(name = "ollamaService", fallbackMethod = "fallbackResponse")
        public String getResponseFromAssistant(String query, String conversationId) {

                log.info("call chatclient from service class");
                return this.chatClient
                                .prompt()
                                // .system("Summarize the response within 200 words")
                                .advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID,
                                                conversationId))

                                .tools(ticketDatabaseTool, emailTool)
                                .system(systemPromptResource)
                                .user(query)
                                .call()
                                .content();
        }

        // Ollama response failed
        private String fallbackResponse(String query, String conversationId, Throwable t) {
                log.info("Ollama response failed");
                return "Ollama response failed";
        }

        public Flux<String> streamResponseFromAssistant(String query, String conversationId) {
                log.info("stream chatclient from service class");
                return this.chatClient
                                .prompt()
                                // .system("Summarize the response within 200 words")
                                .advisors(advisorSpec -> advisorSpec.param(ChatMemory.CONVERSATION_ID, conversationId))

                                .tools(ticketDatabaseTool, emailTool)
                                .system(systemPromptResource)
                                .user(query)
                                .stream()
                                .content();
        }

        @Cacheable(value = "ai_recommandations", key = "#userQuery.trim().toLowerCase()")
        public RecommendationPrescription getGeneralRecommendation(String userQuery) {

                log.info("Cache MISS - Querying LLM for recommendation : {}", userQuery);

                // 1. Initialize the BeanOutputConverter for our new dynamic DTO
                BeanOutputConverter<RecommendationPrescription> converter = new BeanOutputConverter<>(
                                RecommendationPrescription.class);

                System.out.println("Inside AI called 1");
                // 2. Extract the dynamically generated JSON Schema instructions
                String formatInstructions = converter.getFormat();
                System.out.println("Inside AI called 2");
                // 3. Create a universal prompt that handles ANY product category
                String systemPrompt = """
                                You are an expert E-commerce Shopping Assistant JSON API.
                                Analyze the user's query and generate a recommendation prescription.

                                CRITICAL RULES FOR CATEGORIES AND SEARCH CRITERIA:
                                1. For clothing/shirts, you MUST use the exact category "Fashion" (Do NOT use "Apparel" or "Clothing").
                                2. For electronics, use the exact category "Electronics".
                                3. When extracting sizes, you MUST use the key "size" (e.g., "size": "S", "size": "M"). Do NOT use the key "fit".
                                4. When extracting colors, you MUST use the key "color".

                                Extract necessary technical calculations (e.g., room size to AC tonnage).
                                Generate a list of search keywords.
                                Generate a dynamic key-value map of search criteria based on the rules above.
                                CRITICAL SYSTEM REQUIREMENTS:
                                You MUST output ONLY valid JSON. Do not include any conversational text, explanations, intro, or outro.
                                DO NOT wrap the JSON in markdown code blocks.
                                Your output must start with an opening curly brace and end with a closing curly brace.
                                {formatInstructions}
                                """;
                // 4. Bind the variables to the Prompt Template
                PromptTemplate template = new PromptTemplate(systemPrompt);
                // Prompt prompt = template.create(Map.of(
                // "userQuery", userQuery,
                // "formatInstructions", formatInstructions));

                String renderedSystemPrompt = template.render(Map.of("formatInstructions", formatInstructions));

                System.out.println("Inside AI called 3");
                // 5. Call the LLM
                String rawJsonResponse = chatClient.prompt()
                                .system(renderedSystemPrompt) // System role
                                .user(userQuery) // User role
                                .call()
                                .content();

                // Strip out markdown formatting (```json) or conversational text if present
                if (rawJsonResponse != null) {
                        int startIndex = rawJsonResponse.indexOf('{');
                        int endIndex = rawJsonResponse.lastIndexOf('}');
                        if (startIndex != -1 && endIndex != -1 && endIndex >= startIndex) {
                                rawJsonResponse = rawJsonResponse.substring(startIndex, endIndex + 1);
                        }
                }

                // 6. Convert the raw JSON string into the Java Object
                return converter.convert(rawJsonResponse);
        }

        @Cacheable(value = "ai_filtered", key = "#userQuery.trim().toLowerCase()")
        public RecommendationResponse getFilteredRecommendations(String userQuery) {
                // 1. Get structured JSON output from LLM
                RecommendationPrescription prescription = getGeneralRecommendation(userQuery);

                // 2. Build metadata filters dynamically from searchCriteria
                FilterExpressionBuilder builder = new FilterExpressionBuilder();
                Filter.Expression filterExpression = null;
                List<FilterExpressionBuilder.Op> ops = new ArrayList<>();

                // Always enforce the category scope in the initial filter if provided
                if (prescription.getProductCategory() != null && !prescription.getProductCategory().isEmpty()) {
                        ops.add(builder.eq("category", prescription.getProductCategory()));
                }

                if (prescription.getSearchCriteria() != null && !prescription.getSearchCriteria().isEmpty()) {

                        for (Map.Entry<String, Object> entry : prescription.getSearchCriteria().entrySet()) {
                                String key = entry.getKey();
                                Object value = entry.getValue();
                                if (value != null && !key.equalsIgnoreCase("category")) {
                                        // Create individual expressions, e.g. color=='Red'
                                        // Block to handle arrays
                                        if (value instanceof List) {
                                                List<?> list = (List<?>) value;
                                                if (!list.isEmpty()) {
                                                        // Combine list elements with OR (color=='brown' OR
                                                        // color=='beige')
                                                        FilterExpressionBuilder.Op orOp = builder.eq(key,
                                                                        list.get(0).toString());
                                                        for (int i = 1; i < list.size(); i++) {
                                                                orOp = builder.or(orOp, builder.eq(key,
                                                                                list.get(i).toString()));
                                                        }
                                                        ops.add(orOp);
                                                }
                                        } else {
                                                ops.add(builder.eq(key, value.toString()));
                                        }
                                }
                        }

                        // Combine all Op criteria with AND, then call .build() at the end
                        if (!ops.isEmpty()) {
                                FilterExpressionBuilder.Op combinedOp = ops.get(0);

                                for (int i = 1; i < ops.size(); i++) {
                                        combinedOp = builder.and(combinedOp, ops.get(i));
                                }

                                filterExpression = combinedOp.build();

                        }
                }

                // 3. Query Vector Store with dynamic metadata filters
                SearchRequest searchRequest = SearchRequest.builder()
                                .query(userQuery)
                                .topK(5)
                                .similarityThreshold(0.5f)
                                .filterExpression(filterExpression)
                                .build();

                List<Document> matchesDocs = vectorStore.similaritySearch(searchRequest);

                // Fallback: If strict metadata filtering yielded 0 results, do a soft search
                // filtered ONLY by category
                if (matchesDocs.isEmpty()) {
                        Filter.Expression categoryFilter = null;

                        if (prescription.getProductCategory() != null && !prescription.getProductCategory().isEmpty()) {
                                categoryFilter = builder.eq("category", prescription.getProductCategory()).build();
                        }
                        log.info("Strict metadata filter returned 0 results. Falling back to unfiltered similarity search to find nearby matches.");
                        SearchRequest fallbackRequest = SearchRequest.builder()
                                        .query(userQuery)
                                        .topK(5)
                                        .similarityThreshold(0.3f) // Lower similarity threshold slightly for broader
                                        .filterExpression(categoryFilter) // only suggest category if no match found
                                        .build();
                        matchesDocs = vectorStore.similaritySearch(fallbackRequest);
                }

                // 4. Retrieve variant IDs from search results
                List<Long> variantIds = matchesDocs.stream()
                                .map(doc -> doc.getMetadata().get("variantId"))
                                .filter(Objects::nonNull)
                                .map(id -> Long.valueOf(id.toString()))
                                .collect(Collectors.toList());

                if (variantIds.isEmpty()) {
                        return new RecommendationResponse(prescription, new ArrayList<>(), 0);
                }

                // 5. Fetch actual variants from Database (Postgres)
                List<ProductVariants> variants = new ArrayList<>(variantsRepository.findAllById(variantIds));

                // 6. In-Memory Re-ranking (Prioritize high-stock items first)
                variants.sort(Comparator.comparing(ProductVariants::getQuantity, Comparator.reverseOrder()));

                return new RecommendationResponse(prescription, variants, variants.size());

        }

}