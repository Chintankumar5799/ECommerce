package com.ecommerce.demo.agent.search;

import org.springframework.context.ApplicationEvent;

import com.ecommerce.demo.category.entity.ProductVariants;

public class ProductVectorSyncEvent extends ApplicationEvent {
    private final ProductVariants productVariants;

    public ProductVectorSyncEvent(Object source, ProductVariants productVariants) {
        super(source);
        this.productVariants = productVariants;
    }

    public ProductVariants getProductVariants() {
        return productVariants;
    }

}
