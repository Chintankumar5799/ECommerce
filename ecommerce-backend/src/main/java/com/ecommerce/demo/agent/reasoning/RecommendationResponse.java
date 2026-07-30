package com.ecommerce.demo.agent.reasoning;

import java.util.List;

import com.ecommerce.demo.category.entity.ProductVariants;

public class RecommendationResponse {
    private RecommendationPrescription prescription;
    private List<ProductVariants> recommendedProducts;

    private int totalProducts;
    private String explanation;

    public RecommendationResponse() {
    }

    public RecommendationResponse(RecommendationPrescription prescription, List<ProductVariants> recommendedProducts,
            int totalProducts) {
        this.prescription = prescription;
        this.recommendedProducts = recommendedProducts;
        this.totalProducts = totalProducts;
    }

    public RecommendationPrescription getPrescription() {
        return prescription;
    }

    public List<ProductVariants> getRecommendedProducts() {
        return recommendedProducts;
    }

    public void setPrescription(RecommendationPrescription prescription) {
        this.prescription = prescription;
    }

    public void setRecommendedProducts(List<ProductVariants> recommendedProducts) {
        this.recommendedProducts = recommendedProducts;
    }

    public int getTotalProducts() {
        return totalProducts;
    }

    public void setTotalProducts(int totalProducts) {
        this.totalProducts = totalProducts;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }

}
