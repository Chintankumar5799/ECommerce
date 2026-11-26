package com.ecommerce.demo.auth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ecommerce.demo.auth.dto.DashboardResponse;
import com.ecommerce.demo.auth.repository.SellerRepository;
import com.ecommerce.demo.category.entity.Product;
import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductRepository;

@ExtendWith(MockitoExtension.class)
class SellerServiceTest {

    @Mock
    private SellerRepository sellerRepository;

    @Mock
    private ProductRepository productRepository;

    @InjectMocks
    private SellerService sellerService;

    @Test
    @DisplayName("getDashboard() - Returns DashboardResponse for seller")
    void getDashboard_Success() {
        Long sellerId = 5L;

        Product product = new Product();
        ProductVariants variant = new ProductVariants();
        variant.setQuantity(10L);
        product.setProductVariants(List.of(variant));

        when(productRepository.findBySellerId(sellerId)).thenReturn(List.of(product));

        DashboardResponse response = sellerService.getDashboard(sellerId);

        assertNotNull(response);
        assertTrue(response.isApproved());
        assertEquals(0, response.getPendingOrders());
        assertEquals(0, response.getTotalProducts());
        assertEquals(0, response.getTotalRevenue());
    }
}
