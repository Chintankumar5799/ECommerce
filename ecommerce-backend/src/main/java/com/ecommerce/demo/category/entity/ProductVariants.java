package com.ecommerce.demo.category.entity;

import java.util.Iterator;
import java.util.Map;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.type.SqlTypes;

import com.ecommerce.demo.auth.entity.BaseEntity;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "product_variant")
@SQLDelete(sql = "UPDATE product_variant SET deleted=true WHERE variant_id=?")
@SQLRestriction("deleted=false")
public class ProductVariants extends BaseEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long variantId;

	@ManyToOne
	@JoinColumn(name = "productId")
	private Product product;

	@Column(nullable = false)
	private Long price;

	private Long offerPrice;

	private Float discount;

	private Long quantity;

	@Column(name = "deleted")
	private Boolean deleted = false;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(columnDefinition = "jsonb")
	private JsonNode variantAttributes;

	@Version
	private Long version = 0L;

	public long getVariantId() {
		return variantId;
	}

	public void setVariantId(long variantId) {
		this.variantId = variantId;
	}

	public Product getProduct() {
		return product;
	}

	public void setProduct(Product product) {
		this.product = product;
	}

	public Long getPrice() {
		return price;
	}

	public void setPrice(Long price) {
		this.price = price;
	}

	public Long getOfferPrice() {
		return offerPrice;
	}

	public void setOfferPrice(Long offerPrice) {
		this.offerPrice = offerPrice;
	}

	public Float getDiscount() {
		return discount;
	}

	public void setDiscount(Float discount) {
		this.discount = discount;
	}

	public Long getQuantity() {
		return quantity;
	}

	public void setQuantity(Long quantity) {
		this.quantity = quantity;
	}

	public Boolean getDeleted() {
		return deleted;
	}

	public void setDeleted(Boolean deleted) {
		this.deleted = deleted;
	}

	public JsonNode getVariantAttributes() {
		return variantAttributes;
	}

	public void setVariantAttributes(JsonNode variantAttributes) {
		this.variantAttributes = variantAttributes;
	}

	@PrePersist
	@PreUpdate
	public void standardizeJsonMetadata() {
		if (this.variantAttributes != null && this.variantAttributes.isObject()) {
			ObjectMapper mapper = new ObjectMapper();

			ObjectNode standardizedNode = mapper.createObjectNode();

			Iterator<Map.Entry<String, JsonNode>> fields = this.variantAttributes.fields();

			while (fields.hasNext()) {
				Map.Entry<String, JsonNode> field = fields.next();

				// Lowercase the key(e.g. "Shape"->"shape")
				String cleanKey = field.getKey().toLowerCase().trim();

				// If the value is a String, lowercase the value (e.g. "Rectangle","rectangle")
				if (field.getValue().isTextual()) {
					standardizedNode.put(cleanKey, field.getValue().asText().toLowerCase().trim());

				} else {
					// Otherwise keep numbers/booleans as-is

					standardizedNode.set(cleanKey, field.getValue());
				}
			}

			// Replace the dirty JSON with the clean JSON before saving to Postgres!
			this.variantAttributes = standardizedNode;

		}
	}

}
