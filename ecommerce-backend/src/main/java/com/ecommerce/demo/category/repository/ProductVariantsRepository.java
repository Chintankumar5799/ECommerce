package com.ecommerce.demo.category.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.ecommerce.demo.category.entity.ProductVariants;

import jakarta.persistence.LockModeType;
import jakarta.transaction.Transactional;

@Repository
public interface ProductVariantsRepository extends JpaRepository<ProductVariants, Long> {
	@Modifying
	@Transactional
	@Query(value = "CALL public.generate_variants(:productId)", nativeQuery = true)
	void generateVariants(@Param("productId") Long productId);

	@Modifying
	@Transactional
	@Query("UPDATE ProductVariants v SET v.quantity = v.quantity - :qty WHERE v.id = :variantId AND v.quantity >= :qty") 
	int decreaseStock(@Param("variantId") Long variantId, @Param("qty") Long qty);

	@Query("SELECT v FROM ProductVariants v WHERE v.product.id = :productId")
	List<ProductVariants> findByProductId(@Param("productId") Long productId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT v FROM ProductVariants v WHERE v.id = :variantId")
	Optional<ProductVariants> findByIdForUpdate(@Param("variantId") Long variantId);

	// Lexical Search to get product variants
	@Query("SELECT v from ProductVariants v WHERE LOWER(v.product.productName) LIKE LOWER(CONCAT('%',:keyword,'%')) OR LOWER(v.product.subCategory.subCategoryName) LIKE LOWER(CONCAT('%',:keyword,'%'))")
	List<ProductVariants> searchLexical(@Param("keyword") String keyword);
}
