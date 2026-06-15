package com.ecommerce.demo.category.entity;

import java.io.Serializable;
import java.util.List;

import javax.annotation.processing.SupportedSourceVersion;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import com.ecommerce.demo.auth.entity.BaseEntity;
import com.ecommerce.demo.auth.entity.User;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "product")
@SQLDelete(sql = "UPDATE product SET deleted=true WHERE id=?")
@SQLRestriction("deleted=false")
public class Product extends BaseEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private long id;

	@Column(nullable = false)
	private String productName;

	@Column(name = "deleted", nullable = false)
	private Boolean deleted = false;

	@ManyToOne
	@JsonIgnore
	@JoinColumn(name = "sub_category_id")
	private SubCategory subCategory;

	@JsonIgnore
	@OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<Images> images;

	@JsonIgnore
	@OneToMany(mappedBy = "product", cascade = CascadeType.ALL, orphanRemoval = true)
	private List<ProductVariants> productVariants;

	// @Lob
	// @Column(columnDefinition = "json")
	// private List<String> specification;
	// Both above and below approach works but below approach not need to serialize
	// and de-Serialize manually
	// but only for Dbl like postgres where jsonb datatype is there.

	@JdbcTypeCode(SqlTypes.JSON)
	private JsonNode jsonAttributes;

	@ManyToOne
	@JoinColumn(name = "seller_id", nullable = false)
	@JsonIgnore
	private User seller;

	private Long price;
	private Long offerPrice;
	private float discount;

	@Version
	private Long version;
	// @JsonIgnore
	// @OneToMany
	// private ProductVariants productVariants;

	public long getId() {
		return id;
	}

	public void setId(long id) {
		this.id = id;
	}

	public String getProductName() {
		return productName;
	}

	public void setProductName(String productName) {
		this.productName = productName;
	}

	public Boolean getDeleted() {
		return deleted;
	}

	public void setDeleted(Boolean deleted) {
		this.deleted = deleted;
	}

	public SubCategory getSubCategory() {
		return subCategory;
	}

	public void setSubCategory(SubCategory subCategory) {
		this.subCategory = subCategory;
	}

	public long getPrice() {
		return price;
	}

	public void setPrice(long price) {
		this.price = price;
	}

	public long getOfferPrice() {
		return offerPrice;
	}

	public void setOfferPrice(long offerPrice) {
		this.offerPrice = offerPrice;
	}

	public float getDiscount() {
		return discount;
	}

	public void setDiscount(float discount) {
		this.discount = discount;
	}

	public List<Images> getImages() {
		return images;
	}

	public void setImages(List<Images> images) {
		this.images = images;
	}

	public JsonNode getJsonAttributes() {
		return jsonAttributes;
	}

	public void setJsonAttributes(JsonNode jsonAttributes) {
		this.jsonAttributes = jsonAttributes;
	}

	public User getSeller() {
		return seller;
	}

	public void setSeller(User seller) {
		this.seller = seller;
	}

	public List<ProductVariants> getProductVariants() {
		return productVariants;
	}

	public void setProductVariants(List<ProductVariants> productVariants) {
		this.productVariants = productVariants;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + (int) (id ^ (id >>> 32));
		return result;
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj)
			return true;
		if (obj == null)
			return false;
		if (getClass() != obj.getClass())
			return false;
		Product other = (Product) obj;
		if (id != other.id)
			return false;
		return true;
	}

}
