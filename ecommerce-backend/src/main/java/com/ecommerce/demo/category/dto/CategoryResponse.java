package com.ecommerce.demo.category.dto;

import java.io.Serializable;
import java.util.List;

public class CategoryResponse implements Serializable {

	private Long id;
	private String categoryName;
	private List<SubCategoryResponse> subCategoryResponse;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public String getCategoryName() {
		return categoryName;
	}

	public void setCategoryName(String categoryName) {
		this.categoryName = categoryName;
	}

	public List<SubCategoryResponse> getSubCategoryResponse() {
		return subCategoryResponse;
	}

	public void setSubCategoryResponse(List<SubCategoryResponse> subCategoryResponse) {
		this.subCategoryResponse = subCategoryResponse;
	}

}
