package com.ecommerce.demo.cart.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecommerce.demo.cart.entity.Cart;
import com.ecommerce.demo.cart.entity.CartStatus;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {
	@Query("Select e from Cart e where e.user.id = :userId AND e.variant.variantId = :variantId")
	Optional<Cart> findCartByUserIdAndVariantId(@Param("userId") Long userId, @Param("variantId") Long variantId);

	Page<Cart> findByUserIdAndStatus(Long userId, CartStatus status, Pageable pageable);

	List<Cart> findAllByUserIdAndStatus(Long userId, CartStatus status);

	void deleteByUserIdAndVariantVariantId(Long userId, Long variantId);

	// atomic query
	@Modifying
	@Query("UPDATE Cart c SET c.quantity=c.quantity+:quantity WHERE c.user.id=:userId AND c.variant.variantId=:variantId AND c.status=:status")
	int incrementCartQuantity(@Param("userId") Long userId, @Param("variantId") Long variantId,
			@Param("quantity") int quantity, @Param("status") com.ecommerce.demo.cart.entity.CartStatus status);
}
