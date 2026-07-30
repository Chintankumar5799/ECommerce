package com.ecommerce.demo.agent.reasoning;

import java.util.List;
import java.util.Map;

public class RecommendationPrescription {

    private String productCategory;
    private String technicalCalculations;
    private String reasoning;
    private String subCategory;

    // Changed to Object so the LLM can safely return nested JSON like {"roomSize":
    // {"length": 10}}
    private Map<String, Object> searchCriteria;
    private List<String> searchKeywords;

    public String getProductCategory() {
        return productCategory;
    }

    public void setProductCategory(String productCategory) {
        this.productCategory = productCategory;
    }

    public String getTechnicalCalculations() {
        return technicalCalculations;
    }

    public void setTechnicalCalculations(String technicalCalculations) {
        this.technicalCalculations = technicalCalculations;
    }

    public String getReasoning() {
        return reasoning;
    }

    public void setReasoning(String reasoning) {
        this.reasoning = reasoning;
    }

    public Map<String, Object> getSearchCriteria() {
        return searchCriteria;
    }

    public void setSearchCriteria(Map<String, Object> searchCriteria) {
        this.searchCriteria = searchCriteria;
    }

    public List<String> getSearchKeywords() {
        return searchKeywords;
    }

    public void setSearchKeywords(List<String> searchKeywords) {
        this.searchKeywords = searchKeywords;
    }

    public String getSubCategory() {
        return subCategory;
    }

    public void setSubCategory(String subCategory) {
        this.subCategory = subCategory;
    }

}
