package com.ecommerce.demo.agent.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.event.EventListener;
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
                        "Product: %s, Price: $%d, Offer Price: $%d, Global Spec: %s, Variant Specs: %s",
                        variant.getProduct().getProductName(),
                        variant.getPrice(),
                        variant.getOfferPrice(),
                        variant.getProduct().getJsonAttributes() != null
                                ? variant.getProduct().getJsonAttributes().toString()
                                : "{}",
                        variant.getVariantAttributes() != null ? variant.getVariantAttributes().toString() : "{}");

                // 2. Build metadata map dynamically for any product categories
                Map<String, Object> metadata = new HashMap<>();
                metadata.put("productId", variant.getProduct().getId());
                metadata.put("variantId", variant.getVariantId());
                metadata.put("price", variant.getPrice());
                metadata.put("offerPrice", variant.getOfferPrice());

                if (variant.getProduct().getSubCategory() != null) {
                    metadata.put("subCategory", variant.getProduct().getSubCategory().getSubCategoryName());
                    if (variant.getProduct().getSubCategory().getCategory() != null) {
                        metadata.put("category", variant.getProduct().getSubCategory().getCategory().getCategoryName());
                    }
                }

                // Dynamic extraction of JSON attributes from database (handles apparel,
                // electronics, furniture, etc.)
                // 2a. Extract Variant-Specific Attributes (Colors, sizes, firPreference)
                com.fasterxml.jackson.databind.JsonNode vAttributes = variant.getVariantAttributes();
                if (vAttributes != null && vAttributes.isObject()) {
                    java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> vfields = vAttributes
                            .fields();
                    while (vfields.hasNext()) {
                        java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = vfields.next();
                        if (field.getValue() != null && !field.getValue().isNull()) {
                            metadata.put(field.getKey().toLowerCase(), field.getValue().asText().toLowerCase());
                        }
                    }
                }

                // 2b Extract Global Product Attributes (Tech specs, materials, processor)

                com.fasterxml.jackson.databind.JsonNode pAttributes = variant.getProduct().getJsonAttributes();
                if (pAttributes != null && pAttributes.isObject()) {
                    java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> pfields = pAttributes
                            .fields();
                    while (pfields.hasNext()) {
                        java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = pfields.next();
                        if (field.getValue() != null && !field.getValue().isNull()) {
                            metadata.put(field.getKey().toLowerCase(), field.getValue().asText().toLowerCase());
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
                    "Product: %s, Price: $%d, Offer Price: $%d, Global Specs: %s, Variant Specs: %s",
                    variant.getProduct().getProductName(),
                    variant.getPrice(),
                    variant.getOfferPrice(),
                    variant.getProduct().getJsonAttributes() != null
                            ? variant.getProduct().getJsonAttributes().toString()
                            : "{}",
                    variant.getVariantAttributes() != null ? variant.getVariantAttributes().toString() : "{}");

            // 2. Build metadata dynamically
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("productId", variant.getProduct().getId());
            metadata.put("variantId", variant.getVariantId());
            metadata.put("price", variant.getPrice());
            metadata.put("offerPrice", variant.getOfferPrice());

            if (variant.getProduct().getSubCategory() != null) {
                metadata.put("subCategory", variant.getProduct().getSubCategory().getSubCategoryName());
            }

            // 2a. Extract Variant-specific Attributes (Colors, sizes, filePreference)
            com.fasterxml.jackson.databind.JsonNode attributes = variant.getVariantAttributes();
            if (attributes != null && attributes.isObject()) {
                java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> fields = attributes
                        .fields();
                while (fields.hasNext()) {
                    java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = fields.next();
                    if (field.getValue() != null && !field.getValue().isNull()) {
                        metadata.put(field.getKey().toLowerCase(), field.getValue().asText().toLowerCase());
                    }
                }
            }

            // 2b. Extract Global Product Attributes (Tech specs, materials, processor)

            com.fasterxml.jackson.databind.JsonNode pAttributes = variant.getProduct().getJsonAttributes();
            if (pAttributes != null && pAttributes.isObject()) {
                java.util.Iterator<java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode>> pFields = pAttributes
                        .fields();
                while (pFields.hasNext()) {
                    java.util.Map.Entry<String, com.fasterxml.jackson.databind.JsonNode> field = pFields.next();
                    if (field.getValue() != null && !field.getValue().isNull()) {
                        metadata.put(field.getKey().toLowerCase(), field.getValue().asText().toLowerCase());
                    }
                }
            }

            // If both JSONs have the exact same key, the global one will overwrite the
            // variant one here.
            // You can swap the order of 2a and 2b if you want variants to override global
            // specs!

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

    @Async
    @EventListener
    public void handleProductVectorSyncEvent(ProductVectorSyncEvent event) {
        log.info("Caught vector sync event for variant ID:{}", event.getProductVariants().getVariantId());

        // Hand off to existing method to do the actual MariaDB saving!
        ingestProductCatalog(event.getProductVariants());
    }
}
