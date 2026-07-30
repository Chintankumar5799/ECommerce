package com.ecommerce.demo.agent.rules;

import java.util.List;

import com.ecommerce.demo.agent.vision.FaceAnalyzer.FaceShape;

public interface RecommendationRule {
    List<String> getRecommendedShapes(FaceShape faceShape);
}
