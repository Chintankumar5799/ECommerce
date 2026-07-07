package com.ecommerce.demo.helpdesk;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/AI/helpdesk")
public class AIController {

    private final AIService service;

    private final static Logger log = LoggerFactory.getLogger(AIController.class);

    public AIController(AIService service) {
        this.service = service;
    }

    @PostMapping("/v1/call")
    public ResponseEntity<String> getResponse(@RequestBody String query,
            @RequestHeader("ConversationId") String conversationId) {
        log.info("Chat call with " + query + " " + conversationId);
        return ResponseEntity.ok(service.getResponseFromAssistant(query, conversationId));
    }

    @PostMapping("/v1/stream")
    public Flux<String> streamResponse(@RequestBody String query,
            @RequestHeader("ConversationId") String conversationId) {
        log.info("Chat stream with " + query + " " + conversationId);
        return this.service.streamResponseFromAssistant(query, conversationId);
    }

    @GetMapping("/v1/recommendation")
    public ResponseEntity<RecommendationPrescription> getStructuredRecommendation(@RequestParam String query) {
        // Calls your new method that enforces the JSON schema
        RecommendationPrescription response = service.getGeneralRecommendation(query);

        // Spring Boot automatically converts the Java object into a clean JSON response
        return ResponseEntity.ok(response);
    }
}
