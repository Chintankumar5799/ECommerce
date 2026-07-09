package com.ecommerce.demo.helpdesk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductVariantsRepository;

@Service
public class ProductVectorIngestService {

    private final ProductVariantsRepository variantsRepository;
    private final VectorStore vectorStore;
    private static final Logger log = LoggerFactory.getLogger(ProductVectorIngestService.class);

    public ProductVectorIngestService(ProductVariantsRepository variantsRepository, VectorStore vectorStore) {
        this.variantsRepository = variantsRepository;
        this.vectorStore = vectorStore;
    }

    @Transactional(readOnly = true)
    public String ingestProductCatalog() {
        try {
            log.info("Starting product catalog vector ingestion...");
            List<ProductVariants> variants = variantsRepository.findAll();

            if (variants.isEmpty()) {
                log.warn("No product variants found in the database. Ingestion skipped.");
                return "No product variants to ingest.";
            }

            List<Document> documents = new ArrayList<>();

            for (ProductVariants variant : variants) {
                if (variant.getProduct() == null) {
                    continue; // Skip orphaned variants
                }

                // 1. Prepare raw text content for LLM embedding calculations
                String textContent = String.format(
                        "Product: %s, Price: $%d, Offer Price: $%d, Attributes: %s",
                        variant.getProduct().getProductName(),
                        variant.getPrice(),
                        variant.getOfferPrice(),
                        variant.getVariantAttributes() != null ? variant.getVariantAttributes().toString() : "{}");

                // 2. Build metadata map dynamically for any product categories
                Map<String, Object> metadata = new HashMap<>();
                metadata.put("productId", variant.getProduct().getId());
                metadata.put("variantId", variant.getVariantId());
                metadata.put("price", variant.getPrice());
                metadata.put("offerPrice", variant.getOfferPrice());

                if (variant.getProduct().getSubCategory() != null
                        && variant.getProduct().getSubCategory().getCategory() != null) {
                    metadata.put("category", variant.getProduct().getSubCategory().getCategory().getCategoryName());
                }

                // Dynamic extraction of JSON attributes from database (handles apparel,
                // electronics, furniture, etc.)
                com.fasterxml.jackson.databind.JsonNode attributes = variant.getVariantAttributes();
                if (attributes != null && attributes.isObject()) {
                    java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> fields = attributes
                            .fields();
                    while (fields.hasNext()) {
                        java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = fields.next();
                        if (field.getValue() != null && !field.getValue().isNull()) {
                            metadata.put(field.getKey(), field.getValue().asText());
                        }
                    }
                }

                // 3. Prevent duplicate vector insertion using an idempotent, database-valid
                // UUID (Upsert pattern)
                String sourceString = "variant_" + variant.getVariantId();
                String uniqueDocId = java.util.UUID
                        .nameUUIDFromBytes(sourceString.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();

                Document doc = new Document(uniqueDocId, textContent, metadata);
                documents.add(doc);
            }

            // 4. Save to Vector Store (Updates existing rows if uniqueDocId already exists)
            vectorStore.add(documents);
            log.info("Successfully ingested {} product variants into the vector store.", documents.size());
            return "Ingestion complete. Processed " + documents.size() + " variants.";

        } catch (Exception e) {
            log.error("Failed to ingest product catalog to vector database: ", e);
            return "Error during vector ingestion: " + e.getMessage();
        }
    }

    @Async
    @Transactional(readOnly = true)
    public void ingestProductCatalog(ProductVariants variant) {
        if (variant == null || variant.getProduct() == null) {
            log.warn("Cannot ingest null variant or variant without a product.");
            return;
        }

        try {
            log.info("Asynchronously ingesting single product variant ID: {}", variant.getVariantId());

            // 1. Prepare raw text content for embedding
            String textContent = String.format(
                    "Product: %s, Price: $%d, Offer Price: $%d, Attributes: %s",
                    variant.getProduct().getProductName(),
                    variant.getPrice(),
                    variant.getOfferPrice(),
                    variant.getVariantAttributes() != null ? variant.getVariantAttributes().toString() : "{}");

            // 2. Build metadata dynamically
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("productId", variant.getProduct().getId());
            metadata.put("variantId", variant.getVariantId());
            metadata.put("price", variant.getPrice());
            metadata.put("offerPrice", variant.getOfferPrice());

            if (variant.getProduct().getSubCategory() != null &&
                    variant.getProduct().getSubCategory().getCategory() != null) {
                metadata.put("category", variant.getProduct().getSubCategory().getCategory().getCategoryName());
            }

            com.fasterxml.jackson.databind.JsonNode attributes = variant.getVariantAttributes();
            if (attributes != null && attributes.isObject()) {
                java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> fields = attributes
                        .fields();
                while (fields.hasNext()) {
                    java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = fields.next();
                    if (field.getValue() != null && !field.getValue().isNull()) {
                        metadata.put(field.getKey(), field.getValue().asText());
                    }
                }
            }

            // 3. Create document with unique ID (Upsert pattern)
            String sourceString = "variant_" + variant.getVariantId();
            String uniqueDocId = java.util.UUID
                    .nameUUIDFromBytes(sourceString.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            Document doc = new Document(uniqueDocId, textContent, metadata);

            // 4. Save to Vector DB
            vectorStore.add(List.of(doc));
            log.info("Successfully completed async vector ingestion for variant ID: {}", variant.getVariantId());

        } catch (Exception e) {
            log.error("Failed to asynchronously ingest variant ID: " + variant.getVariantId(), e);
        }
    }
}
