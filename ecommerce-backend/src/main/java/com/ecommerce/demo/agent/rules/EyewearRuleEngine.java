package com.ecommerce.demo.agent.rules;

import java.util.List;

import org.springframework.stereotype.Service;

import com.ecommerce.demo.agent.vision.FaceAnalyzer.FaceShape;

@Service
public class EyewearRuleEngine implements RecommendationRule {

    @Override
    public List<String> getRecommendedShapes(FaceShape faceShape) {
        // Hardcoded, deterministic rules. The LLM can never mess this up!
        switch (faceShape) {
            case ROUND:
                return List.of("Square", "Rectangle");
            case SQUARE:
                return List.of("Round", "Oval");
            case OVAL:
                return List.of("Aviator", "Wayfarer", "Square");
            case HEART:
                return List.of("Cat eye", "Round");
            case RECTANGLE:
                return List.of("Round", "Aviator");
            case DIAMOND:
                return List.of("Oval", "Cat eye");
            default:
                return List.of("Wayfarer"); // Safe universal fallback
        }

    }

}