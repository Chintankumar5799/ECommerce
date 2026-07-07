package com.ecommerce.demo.helpdesk;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
// import org.springframework.retry.annotation.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import org.springframework.stereotype.Service;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class AIService {

    private final ChatClient chatClient;
    private final TicketDatabaseTool ticketDatabaseTool;
    private final EmailTool emailTool;

    private final static Logger log = LoggerFactory.getLogger(AIService.class);

    public AIService(ChatClient chatClient, TicketDatabaseTool ticketDatabaseTool, EmailTool emailTool) {
        this.chatClient = chatClient;
        this.ticketDatabaseTool = ticketDatabaseTool;
        this.emailTool = emailTool;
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

    public RecommendationPrescription getGeneralRecommendation(String userQuery) {

        // 1. Initialize the BeanOutputConverter for our new dynamic DTO
        BeanOutputConverter<RecommendationPrescription> converter = new BeanOutputConverter<>(
                RecommendationPrescription.class);

        System.out.println("Inside AI called 1");
        // 2. Extract the dynamically generated JSON Schema instructions
        String formatInstructions = converter.getFormat();
        System.out.println("Inside AI called 2");
        // 3. Create a universal prompt that handles ANY product category
        String systemPrompt = """
                You are an expert E-commerce Shopping Assistant. Analyze the user's query and provide a recommendation.
                Determine the product category (e.g., Electronics, Apparel, Furniture).
                Extract necessary technical calculations (e.g., room size to AC tonnage, or body type to fit).
                Generate a list of search keywords.
                Generate a dynamic key-value map of search criteria based on the category (e.g., "tonnage": "1.5" or "color": "Blue", "fit": "Slim").

                User Query: {userQuery}

                {formatInstructions}
                """;
        // 4. Bind the variables to the Prompt Template
        PromptTemplate template = new PromptTemplate(systemPrompt);
        Prompt prompt = template.create(Map.of(
                "userQuery", userQuery,
                "formatInstructions", formatInstructions));

        System.out.println("Inside AI called 3");
        // 5. Call the LLM
        String rawJsonResponse = chatClient.prompt(prompt)
                .call()
                .content();
        // 6. Convert the raw JSON string into the Java Object
        return converter.convert(rawJsonResponse);
    }

}
