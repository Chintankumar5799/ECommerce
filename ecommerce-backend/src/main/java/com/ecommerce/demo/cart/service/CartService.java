package com.ecommerce.demo.cart.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import com.ecommerce.demo.auth.dto.AppConstants;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.cart.dto.CartResponse;
import com.ecommerce.demo.cart.entity.Cart;
import com.ecommerce.demo.cart.entity.CartStatus;
import com.ecommerce.demo.cart.repository.CartRepository;
import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductVariantsRepository;
import com.ecommerce.demo.exception.InsufficientStockException;
import com.ecommerce.demo.exception.ResourceNotFoundException;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CartService {

	private final CartRepository cartRepository;
	private final ProductVariantsRepository productVariantsRepository;
	private static final Logger log = LoggerFactory.getLogger(CartService.class);

	public CartService(CartRepository cartRepository, ProductVariantsRepository productVariantsRepository) {
		this.cartRepository = cartRepository;
		this.productVariantsRepository = productVariantsRepository;
	}

	@Transactional
	public CartResponse addToCart(Long userId, Long variantId, int quantity) {
		if (quantity <= 0) {
			throw new IllegalArgumentException("Quantity must be greater than 0");
		}
		if (quantity > AppConstants.MAX_CART_LIMIT) {
			throw new IllegalArgumentException(
					"You can only add a maximum of " + AppConstants.MAX_CART_LIMIT + " units of this item. ");
		}

		ProductVariants variant = productVariantsRepository.findById(variantId)
				.orElseThrow(() -> new ResourceNotFoundException("Product variant not found with ID : " + variantId));
		Cart cart = new Cart();
		Optional<Cart> existingProduct = cartRepository.findCartByUserIdAndVariantId(userId, variantId);

		if (existingProduct.isPresent()) {
			cart = existingProduct.get();

			if (cart.getStatus() == CartStatus.CART) {
				int newTotalQuantity = cart.getQuantity() + quantity;

				if (newTotalQuantity > AppConstants.MAX_CART_LIMIT) {
					throw new IllegalArgumentException("You can only have a maximum of " + AppConstants.MAX_CART_LIMIT
							+ " units of this item in your cart.");
				}
				if (newTotalQuantity > variant.getQuantity()) {
					throw new InsufficientStockException("Cannot add item. Requested quantity" + newTotalQuantity
							+ " Exceeds available stock " + variant.getQuantity());
				}
				// ATOMIC QUERY: Instantly update the DB with absolute mathematical precision
				cartRepository.incrementCartQuantity(userId, variantId, quantity, CartStatus.CART);

				// Update the Java object so the response returns the correct new quantity
				cart.setQuantity(cart.getQuantity() + quantity);
			} else {
				// Validation: Request Qty must be <= Available Stock
				if (quantity > variant.getQuantity()) {
					throw new InsufficientStockException("Cannot add item. Requested quantity " + quantity
							+ " exceeds available stock " + variant.getQuantity());
				}

				// Item was in wishlist, change status to cart and save normally
				cart.setStatus(CartStatus.CART);
				cart.setQuantity(quantity);
				cart = cartRepository.save(cart);
			}
		} else {

			if (quantity > variant.getQuantity()) {
				throw new InsufficientStockException("Cannot add item. Requested quantity " + quantity
						+ " exceeds available stock " + variant.getQuantity());
			}

			// Brand new item being added to cart
			User user = new User();
			user.setId(userId);

			ProductVariants productVariants = new ProductVariants();
			productVariants.setVariantId(variantId);

			cart.setUser(user);
			cart.setVariant(productVariants);
			cart.setQuantity(quantity);
			cart.setStatus(CartStatus.CART);

			cart = cartRepository.save(cart);
		}
		if (cart == null) {
			log.warn("product with variantid not successfully saved {} for userId {}", variantId, userId);
		}
		CartResponse cartResponse = new CartResponse();
		cartResponse.setId(cart.getId());
		cartResponse.setUserId(cart.getUser().getId());
		cartResponse.setQuantity(cart.getQuantity());
		cartResponse.setVariantId(cart.getVariant().getVariantId());
		cartResponse.setStatus(cart.getStatus());

		return cartResponse;
	}

	@Transactional
	public CartResponse addToWishlist(Long userId, Long variantId) {
		Cart cart = new Cart();
		Optional<Cart> existingProduct = cartRepository.findCartByUserIdAndVariantId(userId, variantId);

		if (existingProduct.isPresent()) {
			cart = existingProduct.get();

			if (cart.getStatus() == CartStatus.WISHLIST) {
				log.info("Product variant {} is already in user {}'s wishlist.", variantId, userId);
			} else {
				cart.setStatus(CartStatus.WISHLIST);
				cart.setQuantity(1);
				cart = cartRepository.save(cart);
			}
		} else {
			User user = new User();
			user.setId(userId);

			ProductVariants productVariants = new ProductVariants();
			productVariants.setVariantId(variantId);

			cart.setUser(user);
			cart.setVariant(productVariants);
			cart.setQuantity(1);
			cart.setStatus(CartStatus.WISHLIST);
			// Save new records
			cart = cartRepository.save(cart);
		}

		// Cart savedProduct = cartRepository.save(cart);
		CartResponse cartResponse = new CartResponse();
		cartResponse.setId(cart.getId());
		cartResponse.setUserId(cart.getUser().getId());
		cartResponse.setQuantity(cart.getQuantity());
		cartResponse.setVariantId(cart.getVariant().getVariantId());
		cartResponse.setStatus(cart.getStatus());

		return cartResponse;
	}

	@Transactional
	public CartResponse changeStatus(Long userId, Long variantId) {
		Cart cart = cartRepository.findCartByUserIdAndVariantId(userId, variantId)
				.orElseThrow(() -> new ResourceNotFoundException("No product found"));

		log.info("Inside service class to change status of product with userId {} and variantId {} ", userId,
				variantId + " status " + cart.getStatus());
		if (cart.getStatus() == CartStatus.CART) {
			cart.setStatus(CartStatus.WISHLIST);
			cart.setQuantity(1);
		} else if (cart.getStatus() == CartStatus.WISHLIST) {
			ProductVariants variant = cart.getVariant();
			if (variant == null || variant.getQuantity() < 1) {
				throw new InsufficientStockException("Cannot move item to cart. This item is out of stock!");
			}

			cart.setStatus(CartStatus.CART);
			cart.setQuantity(1);
		}

		Cart updatedStatus = cartRepository.save(cart);
		log.info("Inside updateStatus {}", updatedStatus);
		CartResponse cartResponse = new CartResponse();
		cartResponse.setId(updatedStatus.getId());
		cartResponse.setUserId(updatedStatus.getUser().getId());
		cartResponse.setQuantity(updatedStatus.getQuantity());
		cartResponse.setVariantId(updatedStatus.getVariant().getVariantId());

		return cartResponse;
	}

	@Transactional(readOnly = true)
	public Page<CartResponse> getCartDetails(Long userId, int page, int size) {
		Pageable pageable = PageRequest.of(page, size);
		Page<Cart> cartPage = cartRepository.findByUserIdAndStatus(userId, CartStatus.CART, pageable);

		return cartPage.map(cart -> {
			CartResponse cartResponse = new CartResponse();
			cartResponse.setId(cart.getId());
			cartResponse.setQuantity(cart.getQuantity());
			cartResponse.setStatus(cart.getStatus());
			cartResponse.setUserId(cart.getUser().getId());

			ProductVariants variant = cart.getVariant();
			if (variant != null) {
				cartResponse.setVariantId(variant.getVariantId());
				cartResponse.setPrice(variant.getPrice());
				cartResponse.setOfferPrice(variant.getOfferPrice());
				cartResponse.setVariantAttributes(variant.getVariantAttributes());
				if (variant.getProduct() != null) {
					cartResponse.setProductName(variant.getProduct().getProductName());
				}
			}

			return cartResponse;
		});
	}

	@Transactional(readOnly = true)
	public Page<CartResponse> getWishlistDetails(Long userId, int page, int size) {
		Pageable pageable = PageRequest.of(page, size);

		// Filter wishlist status
		Page<Cart> wishlistPage = cartRepository.findByUserIdAndStatus(userId, CartStatus.WISHLIST, pageable);
		return wishlistPage.map(this::convertToCartResponse);
	}

	private CartResponse convertToCartResponse(Cart cart) {
		CartResponse cartResponse = new CartResponse();
		cartResponse.setId(cart.getId());
		cartResponse.setQuantity(cart.getQuantity());
		cartResponse.setStatus(cart.getStatus());
		cartResponse.setUserId(cart.getUser().getId());

		ProductVariants variant = cart.getVariant();
		if (variant != null) {
			cartResponse.setVariantId(variant.getVariantId());
			cartResponse.setPrice(variant.getPrice());
			cartResponse.setOfferPrice(variant.getOfferPrice());
			cartResponse.setVariantAttributes(variant.getVariantAttributes());

			if (variant.getProduct() != null) {
				cartResponse.setProductName(variant.getProduct().getProductName());
			}
		}
		return cartResponse;
	}

	@Transactional
	public String removeItem(Long userId, Long variantId) {
		cartRepository.deleteByUserIdAndVariantVariantId(userId, variantId);
		return "Item removed Successfully";
	}
}
