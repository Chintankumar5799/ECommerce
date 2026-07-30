package com.ecommerce.demo.agent.reasoning;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.content.Media;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
// import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
// import org.springframework.retry.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.multipart.MultipartFile;

import com.ecommerce.demo.agent.rules.EyewearRuleEngine;
import com.ecommerce.demo.agent.rules.SecurityAndPiiAdvisor;
import com.ecommerce.demo.agent.vision.FaceAnalyzer;
import com.ecommerce.demo.agent.vision.FaceAnalyzer.FaceShape;
import com.ecommerce.demo.agent.vision.ModelLoader;
import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductVariantsRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.djl.modality.cv.Image;
import ai.djl.modality.cv.ImageFactory;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class AIService {

        private final ChatClient chatClient;
        private final EmailTool emailTool;
        private final VectorStore vectorStore;
        private final ProductVariantsRepository variantsRepository;
        private final FaceAnalyzer faceAnalyzer;
        private final EyewearRuleEngine eyewearRuleEngine;
        private final ModelLoader modelLoader;
        private final SecurityAndPiiAdvisor securityAdvisor;

        private final static Logger log = LoggerFactory.getLogger(AIService.class);

        public AIService(ChatClient chatClient, EmailTool emailTool,
                        VectorStore vectorStore, ProductVariantsRepository productVariantsRepository,
                        FaceAnalyzer faceAnalyzer, EyewearRuleEngine eyewearRuleEngine, ModelLoader modelLoader,
                        SecurityAndPiiAdvisor securityAdvisor) {
                this.chatClient = chatClient;

                this.emailTool = emailTool;
                this.vectorStore = vectorStore;
                this.variantsRepository = productVariantsRepository;
                this.faceAnalyzer = faceAnalyzer;
                this.eyewearRuleEngine = eyewearRuleEngine;
                this.modelLoader = modelLoader;
                this.securityAdvisor = securityAdvisor;
        }

        @Value("classpath:/helpdesk-system.st")
        private Resource systemPromptResource;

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
                                CRITICAL TAXONOMY RULES (YOU MUST CHOOSE ONLY FROM THESE):
                                Valid Categories and their exact SubCategories:
                                1. Category: "Fashion" -> SubCategories: ["Eyewear", "Shirts", "Pants", "Shoes", "Accessories"]
                                2. Category: "Electronics" -> SubCategories: ["Laptops", "Smartphones", "Audio", "Accessories"]
                                3. Category: "Home" -> SubCategories: ["Furniture", "Decor", "Appliances"]

                                RULES FOR CATEGORIES AND SEARCH CRITERIA:
                                1. You MUST set `productCategory` and `subCategory` STRICTLY from the lists above. E.g. for Sunglasses, use Category: "Fashion", SubCategory: "Eyewear". Do NOT invent categories like "Sunglasses".
                                2. DO NOT extract brand names (like Ray-Ban or RayBun) into the JSON `searchCriteria`. Put brand names in the `searchKeywords` list instead.
                                3. When extracting sizes, use the key "size".
                                4. When extracting colors, use the key "color".

                                STYLING AND PERSONALIZATION RULES (YOU MUST FOLLOW THESE EXACTLY):
                                6. For Eyewear / Sunglasses, translate face shapes into frame shapes. Output this as the exact key "shape".
                                        - IF face is "Round" -> shape MUST BE "Square" or "Rectangular".
                                        - IF face is "Square" -> shape MUST BE "round" or "Oval".
                                        - IF face is "Oval" -> shape MUST BE "Aviator" or "Wayfarer".
                                        - IF face is "Heart" -> shape MUST BE "Cat eye" or "round".

                                7. For Fashion / Clothing, translate body shapes/preferences into fit styles. Output this as the key "fitPreference".
                                        - "Athletic" or "Muscular" -> "Slim fit" or "Tapered".
                                        - "Plus size" or "Curvy" -> "Relaxed Fit" or "A-line".
                                        - "Tall and thin" -> "Regular Fit" or "Straight".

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
                // 5. Call the LLM (Using a random UUID to bypass Chat Memory for this stateless
                // intent parsing step)
                String rawJsonResponse = chatClient.prompt()
                                .system(renderedSystemPrompt) // System role
                                .user(userQuery) // User role
                                .advisors(a -> a.param("chat_memory_conversation_id",
                                                java.util.UUID.randomUUID().toString()))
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

                return executeVectorSearch(prescription, userQuery);
        }

        public RecommendationResponse executeVectorSearch(RecommendationPrescription prescription, String userQuery) {
                // 2. Build metadata filters dynamically from searchCriteria
                FilterExpressionBuilder builder = new FilterExpressionBuilder();
                Filter.Expression filterExpression = null;
                List<FilterExpressionBuilder.Op> ops = new ArrayList<>();

                // Always enforce the category scope in the initial filter if provided
                if (prescription.getProductCategory() != null && !prescription.getProductCategory().isEmpty()) {
                        ops.add(builder.eq("category", prescription.getProductCategory()));
                }

                if (prescription.getSubCategory() != null && !prescription.getSubCategory().isEmpty()) {
                        ops.add(builder.eq("subCategory", prescription.getSubCategory()));
                }
                if (prescription.getSearchCriteria() != null && !prescription.getSearchCriteria().isEmpty()) {

                        for (Map.Entry<String, Object> entry : prescription.getSearchCriteria().entrySet()) {
                                String key = entry.getKey().toLowerCase();
                                Object value = entry.getValue();
                                if (value != null && !key.equalsIgnoreCase("category")
                                                && !key.equalsIgnoreCase("subCategory")) {
                                        // Create individual expressions, e.g. color=='Red'
                                        // Block to handle arrays
                                        if (value instanceof List) {
                                                List<?> list = (List<?>) value;
                                                if (!list.isEmpty()) {
                                                        // Combine list elements with OR (color=='brown' OR
                                                        // color=='beige')
                                                        FilterExpressionBuilder.Op orOp = builder.eq(key,
                                                                        list.get(0).toString().toLowerCase());
                                                        for (int i = 1; i < list.size(); i++) {
                                                                orOp = builder.or(orOp, builder.eq(key,
                                                                                list.get(i).toString().toLowerCase()));
                                                        }
                                                        ops.add(orOp);
                                                }
                                        } else {
                                                ops.add(builder.eq(key, value.toString().toLowerCase()));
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

                // 2. Query Vector Store with dynamic metadata filters
                SearchRequest searchRequest = SearchRequest.builder()
                                .query(userQuery)
                                .topK(5)
                                .similarityThreshold(0.0f) // Lower this si we can't throw away valid metadata matches!
                                .filterExpression(filterExpression)
                                .build();

                List<Document> matchesDocs = vectorStore.similaritySearch(searchRequest);

                // 3. Fallback: If strict metadata filtering yielded 0 results, do a soft search
                // filtered ONLY by category
                if (matchesDocs.isEmpty()) {
                        Filter.Expression fallbackFilter = null;

                        // Prioritize subCategory for the soft fallback to prevent crossing over (e.g.
                        // from eyewear to shirts)
                        if (prescription.getSubCategory() != null && !prescription.getSubCategory().isEmpty()) {
                                fallbackFilter = builder.eq("subCategory", prescription.getSubCategory()).build();
                        } else if (prescription.getProductCategory() != null
                                        && !prescription.getProductCategory().isEmpty()) {
                                fallbackFilter = builder.eq("category", prescription.getProductCategory()).build();
                        }
                        log.info("Strict metadata filter returned 0 results. Falling back to unfiltered similarity search to find nearby matches.");
                        SearchRequest fallbackRequest = SearchRequest.builder()
                                        .query(userQuery)
                                        .topK(5)
                                        .similarityThreshold(0.3f) // Lower similarity threshold slightly for broader
                                        .filterExpression(fallbackFilter) // only suggest category if no match found
                                        .build();
                        matchesDocs = vectorStore.similaritySearch(fallbackRequest);
                }

                // 4. Retrieve variant IDs from search results
                List<Long> variantIds = matchesDocs.stream()
                                .map(doc -> doc.getMetadata().get("variantId"))
                                .filter(Objects::nonNull)
                                .map(id -> Long.valueOf(id.toString()))
                                .collect(Collectors.toList());

                // if (variantIds.isEmpty()) {
                // return new RecommendationResponse(prescription, new ArrayList<>(), 0);
                // }

                // 5. Fetch actual variants from Database (Postgres)
                List<ProductVariants> semanticVariants = new ArrayList<>();

                if (!variantIds.isEmpty()) {
                        semanticVariants = new ArrayList<>(variantsRepository.findAllById(variantIds));
                }

                // 6. Lexical Serach (Extract keyword matching in postgres)
                Set<ProductVariants> lexicalVariantsSet = new HashSet<>();

                if (prescription.getSearchKeywords() != null && !prescription.getSearchKeywords().isEmpty()) {

                        for (String keyword : prescription.getSearchKeywords()) {
                                lexicalVariantsSet.addAll(variantsRepository.searchLexical(keyword.trim()));
                        }
                } else {
                        lexicalVariantsSet.addAll(variantsRepository.searchLexical(userQuery.trim()));
                }
                // variantsRepository.searchLexical(userQuery);

                List<ProductVariants> lexicalVariants = new ArrayList<>(lexicalVariantsSet);

                if (semanticVariants.isEmpty() && lexicalVariants.isEmpty()) {
                        return new RecommendationResponse(prescription, new ArrayList<>(), 0);
                }

                // 7. Hybrid Merge: Reciprocal Rank Fusion (RRF)
                Map<Long, Double> rrfScores = new HashMap<>();
                int k = 60; // Standard RRF smoothng constant

                // Score Semantic Results
                for (int i = 0; i < semanticVariants.size(); i++) {
                        Long id = semanticVariants.get(i).getVariantId();
                        double score = 1.0 / (k + i + 1); // Rank starts at 1

                        rrfScores.put(id, rrfScores.getOrDefault(id, 0.0) + score);
                }

                // Score Lexical Results
                for (int i = 0; i < lexicalVariants.size(); i++) {
                        Long id = lexicalVariants.get(i).getVariantId();
                        double score = 1.0 / (k + i + 1);
                        rrfScores.put(id, rrfScores.getOrDefault(id, 0.0) + score);
                }

                // Merge deduplicated variants
                Map<Long, ProductVariants> allVariantsMap = new HashMap<>();

                semanticVariants.forEach(v -> allVariantsMap.put(v.getVariantId(), v));
                lexicalVariants.forEach(v -> allVariantsMap.put(v.getVariantId(), v));

                List<ProductVariants> hybridResults = new ArrayList<>(allVariantsMap.values());

                // 8. Re-rank based on combined RRF score (highest score first)
                hybridResults.sort((v1, v2) -> {
                        Double score1 = rrfScores.get(v1.getVariantId());
                        Double score2 = rrfScores.get(v2.getVariantId());

                        return Double.compare(score2, score1);
                });

                // Top 5 Hybrid Results
                if (hybridResults.size() > 5) {
                        hybridResults = hybridResults.subList(0, 5);
                }

                return new RecommendationResponse(prescription, hybridResults, hybridResults.size());

        }

        public RecommendationResponse getVisionFilteredRecommendations(
                        org.springframework.web.multipart.MultipartFile image, String userQuery) throws IOException {

                log.info("Processing Multimodal Vision Request...");

                // 1. Convert the uploaded image into a Spring AI Media object
                Media media = new Media(MimeTypeUtils.IMAGE_JPEG, new ByteArrayResource(image.getBytes()));

                // 2. Prepare the UserMessage with BOTH the text query and the image media
                UserMessage userMessage = org.springframework.ai.chat.messages.UserMessage.builder()
                                .text(userQuery)
                                .media(media)
                                .build();

                // 3. Setup the Output Converter
                BeanOutputConverter<RecommendationPrescription> converter = new BeanOutputConverter<>(
                                RecommendationPrescription.class);
                String formatInstructions = converter.getFormat();

                // 4. Create the System Prompt explicitly telling the AI to analyze the image
                String systemPromptText = """
                                You are a Multimodal E-commerce Shopping Assistant.
                                Analyze BOTH the user's text query AND the uploaded image (e.g., detect their face shape from a selfie, or their current clothing style).

                                CRITICAL INSTRUCTIONS FOR IMAGES:
                                If the user uploads a selfie and asks for eyewear, analyze their facial proportions and detect their face shape.
                                Translate their detected face shape into frame shapes using these strict rules:
                                - IF face is "Round" -> shape MUST BE "Square" or "Rectangular".
                                - IF face is "Square" -> shape MUST BE "round" or "Oval".
                                - IF face is "Oval" -> shape MUST BE "Aviator" or "Wayfarer".
                                - IF face is "Heart" -> shape MUST BE "Cat eye" or "round".

                                ALWAYS set productCategory to "Fashion" and subCategory to "Eyewear" for eyewear items.

                                                                EXTREMELY IMPORTANT: Do NOT echo the JSON schema back to me. You must output a fully populated JSON object matching this exact structure:
                                {jsonExample}

                                You MUST output ONLY valid JSON.
                                {formatInstructions}

                                """;

                PromptTemplate template = new PromptTemplate(systemPromptText);
                String jsonExample = """
                                {
                                    "productCategory": "Fashion",
                                    "subCategory": "Eyewear",
                                    "reasoning": "<Analyze the image and explain the face shape you detected>",
                                    "searchCriteria": { "shape": ["<shape1>", "<shape2>"] }
                                }
                                """;
                String renderedSystemPrompt = template.render(Map.of(
                                "formatInstructions", formatInstructions,
                                "jsonExample", jsonExample));
                org.springframework.ai.chat.messages.SystemMessage systemMessage = new org.springframework.ai.chat.messages.SystemMessage(
                                renderedSystemPrompt);

                // 5. Call the Multimodal LLM (Requires a vision model like GPT-4o, Claude 3.5
                // Sonnet, or LLaVA-Ollama)
                Prompt prompt = new Prompt(List.of(systemMessage, userMessage));
                String rawJsonResponse = chatClient.prompt(prompt).call().content();

                // Add this log so we can see what the LLM actually generated!
                log.info("RAW LLM JSON RESPONSE: \n{}", rawJsonResponse);

                // 6. Clean JSON (Strip markdown blocks)
                if (rawJsonResponse != null) {
                        int startIndex = rawJsonResponse.indexOf('{');
                        int endIndex = rawJsonResponse.lastIndexOf('}');
                        if (startIndex != -1 && endIndex != -1 && endIndex >= startIndex) {
                                rawJsonResponse = rawJsonResponse.substring(startIndex, endIndex + 1);
                        }
                }

                // Handle LLM wrapping the JSON inside a "prescription" key

                try {
                        ObjectMapper mapper = new ObjectMapper();

                        JsonNode rootNode = mapper.readTree(rawJsonResponse);

                        if (rootNode.has("prescription")) {
                                rawJsonResponse = rootNode.get("prescription").toString();
                        }

                } catch (Exception e) {
                        log.warn("LLM did not return a 'prescription' field, Attempting direct parse...");
                }

                // 7. Parse the Prescription
                RecommendationPrescription prescription = converter.convert(rawJsonResponse);

                return executeVectorSearch(prescription, userQuery);
        }

        public RecommendationResponse getVisionFilterRecommendationResponse(MultipartFile image, String query)
                        throws Exception {
                System.out.println("STARTING DETERMINISTIC AI PIPELINE");

                // 1. Convert the raw HTTP upload into a DJL Image Matrix
                Image djlImage = ImageFactory.getInstance().fromInputStream(image.getInputStream());

                // 2. Pass the image to our ModelLoader (which runs the ONNX C++ Engine)
                float[] realLandmarks = modelLoader.analyzeFace(djlImage);

                // 4. Pass the REAL landmarks to the FaceAnalyzer
                FaceShape faceShape = faceAnalyzer.determineFaceShape(realLandmarks);

                System.out.println("1. Vision pipeline detected: " + faceShape);

                // 2. Rule Engine
                // Ask the strategy pattern what glasses fit this face
                java.util.List<String> recommendedFrames = eyewearRuleEngine.getRecommendedShapes(faceShape);

                System.out.println("2. Rule Engine mapped face to safe frames: " + recommendedFrames);

                // 3. Vector Database Search (Phase 7)
                // Dynamically build the exact SQL Metadata filter based on the Rule Engine's
                // output
                FilterExpressionBuilder builder = new FilterExpressionBuilder();

                // add .toLowerCase just like we did earlier to prevent case-sensitivity
                // crashes!
                FilterExpressionBuilder.Op categoryFilter = builder.and(
                                builder.eq("category", "Fashion"),
                                builder.eq("subCategory", "Eyewear"));

                FilterExpressionBuilder.Op shapeFilter = builder.eq("shape", recommendedFrames.get(0).toLowerCase());

                for (int i = 1; i < recommendedFrames.size(); i++) {
                        shapeFilter = builder.or(shapeFilter, builder.eq("shape",
                                        recommendedFrames.get(i).toLowerCase()));
                }

                // Combine category and shape filters
                FilterExpressionBuilder.Op combinedFilter = builder.and(categoryFilter, shapeFilter);

                SearchRequest searchRequest = SearchRequest.builder().query(query)
                                .topK(5)
                                .filterExpression(combinedFilter.build())
                                .build();

                List<Document> vectorMatches = vectorStore.similaritySearch(searchRequest);

                // Removed the fallback search entirely! If we don't have the exact frames the
                // Rule Engine demands,
                // we should NOT recommend shirts or phones. We should simply return 0 results!
                // 4. Extract Variant IDs from Vector Search
                List<Long> variantIds = vectorMatches.stream()
                                .map(doc -> doc.getMetadata().get("variantId"))
                                .filter(Objects::nonNull)
                                .map(id -> Long.valueOf(id.toString()))
                                .collect(Collectors.toList());

                List<ProductVariants> semanticVariants = new ArrayList<>();
                if (!variantIds.isEmpty()) {
                        semanticVariants = new ArrayList<>(variantsRepository.findAllById(variantIds));
                }

                // 5. [FIXED] Lexical Search (RRF) Integration
                List<ProductVariants> lexicalVariants = variantsRepository.searchLexical(query.trim());

                // 6. Hybrid Merge: Reciprocal Rank Fusion (RRF)
                Map<Long, Double> rrfScores = new HashMap<>();
                int k = 60; // Standard RRF smoothing constant

                for (int i = 0; i < semanticVariants.size(); i++) {
                        Long id = semanticVariants.get(i).getVariantId();
                        rrfScores.put(id, rrfScores.getOrDefault(id, 0.0) + (1.0 / (k + i + 1)));
                }

                for (int i = 0; i < lexicalVariants.size(); i++) {
                        Long id = lexicalVariants.get(i).getVariantId();
                        rrfScores.put(id, rrfScores.getOrDefault(id, 0.0) + (1.0 / (k + i + 1)));
                }

                Map<Long, ProductVariants> allVariantsMap = new HashMap<>();
                semanticVariants.forEach(v -> allVariantsMap.put(v.getVariantId(), v));
                lexicalVariants.forEach(v -> allVariantsMap.put(v.getVariantId(), v));

                List<ProductVariants> hybridResults = new ArrayList<>(allVariantsMap.values());
                hybridResults.sort((v1, v2) -> Double.compare(rrfScores.get(v2.getVariantId()), rrfScores.get(v1.getVariantId())));

                if (hybridResults.size() > 5) {
                        hybridResults = hybridResults.subList(0, 5);
                }

                System.out.println("--- PIPELINE COMPLETE ---");

                // 7. Format the database results into a readable String for the LLM explanation
                StringBuilder context = new StringBuilder();
                for (ProductVariants variant : hybridResults) {
                        context.append("Product: ").append(variant.getProduct().getProductName())
                               .append(" (Shape: ").append(variant.getVariantAttributes().get("shape").asText()).append(")\n");
                }

                // 8. Give the LLM its strict persona using Java IF/ELSE logic
                String systemPrompt;
                if (hybridResults.isEmpty()) {
                        systemPrompt = "You are an elite virtual stylist. The user uploaded a selfie, and our Computer Vision system detected their face shape is "
                                        + faceShape + ".\n" +
                                        "However, we currently have 0 matching frames in stock.\n" +
                                        "Write a polite, 1-sentence apology explaining that we don't have any "
                                        + faceShape + "-compatible frames in stock right now.";
                } else {
                        systemPrompt = "You are an elite virtual stylist. The user uploaded a selfie, and our Computer Vision system detected their face shape is "
                                        + faceShape + ".\n" +
                                        "Our deterministic rule engine has ALREADY VERIFIED that the following frames are perfectly compatible with their face:\n"
                                        + context.toString() + "\n" +
                                        "Write a friendly 2-sentence explanation telling the user WHY the shapes of these specific frames complement and balance their "
                                        + faceShape + " face.\n" +
                                        "Trust the context completely. Do NOT apologize. Do NOT hallucinate products that aren't in the context.";
                }

                // 9. Let the LLM generate the human-readable explanation
                String aiExplanation = chatClient.prompt()
                                .system(systemPrompt)
                                .user("Explain my recommendations!").call().content();

                com.ecommerce.demo.agent.reasoning.RecommendationResponse finalResponse = new com.ecommerce.demo.agent.reasoning.RecommendationResponse();
                finalResponse.setExplanation(aiExplanation);
                finalResponse.setRecommendedProducts(hybridResults);
                finalResponse.setTotalProducts(hybridResults.size());

                return finalResponse;

        }

}