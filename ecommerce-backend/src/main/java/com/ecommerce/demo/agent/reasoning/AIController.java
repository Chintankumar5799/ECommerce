package com.ecommerce.demo.agent.reasoning;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.ecommerce.demo.agent.reasoning.RecommendationPrescription;
import com.ecommerce.demo.agent.reasoning.RecommendationResponse;
import com.ecommerce.demo.agent.search.ProductVectorIngestService;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/AI/helpdesk")
public class AIController {

    private final AIService service;
    private final ProductVectorIngestService ingestService;

    private final static Logger log = LoggerFactory.getLogger(AIController.class);

    public AIController(AIService service, ProductVectorIngestService ingestService) {
        this.service = service;
        this.ingestService = ingestService;
    }

    // @GetMapping("/v1/recommendation")
    // public ResponseEntity<RecommendationPrescription>
    // getStructuredRecommendation(@RequestParam String query) {
    // // Calls your new method that enforces the JSON schema
    // RecommendationPrescription response =
    // service.getGeneralRecommendation(query);

    // // Spring Boot automatically converts the Java object into a clean JSON
    // response
    // return ResponseEntity.ok(response);
    // }

    @GetMapping("/v1/recommendation")
    public ResponseEntity<RecommendationResponse> getStructuredRecommendation(@RequestParam String query) {
        // Calls your new method that enforces the JSON schema
        RecommendationResponse response = service.getFilteredRecommendations(query);

        // Spring Boot aut
        // omatically converts the Java object into a clean JSON response
        return ResponseEntity.ok(response);
    }

    @PostMapping(value = "/v1/vision/recommendation", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<RecommendationResponse> getVisionRecommendation(
            @RequestPart("image") MultipartFile image,
            @RequestPart("query") String query) {

        try {
            RecommendationResponse response = service.getVisionFilterRecommendationResponse(image, query);
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Vision AI processing failed", e);
            return ResponseEntity.internalServerError().build();
        }
    }

    @GetMapping("/v1/ingest")
    public ResponseEntity<String> triggerIngestion() {
        String result = ingestService.ingestProductCatalog();
        return ResponseEntity.ok(result);
    }
}
