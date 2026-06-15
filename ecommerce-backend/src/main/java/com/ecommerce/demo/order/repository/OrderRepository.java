package com.ecommerce.demo.order.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.data.jpa.repository.Query;
import com.ecommerce.demo.order.entity.Order;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {

	Page<Order> findByUserId(Long userId, Pageable pageable);

	// INTENTIONALLY SLOW QUERY FOR DB PRACTICE
	// This will force a Sequential Scan over 5 million rows
	@Query("SELECT o FROM Order o WHERE o.address LIKE %:keyword% ORDER BY o.totalAmount DESC")
	List<Order> findSlowReportByAddress(@org.springframework.data.repository.query.Param("keyword") String keyword,
			Pageable pageable);

	@Query("SELECT o from Order o WHERE o.user.id=:userId AND o.id<:lastOrderId ORDER BY o.id DESC LIMIT 10")
	List<Order> getNextPage(@Param("userId") Long userId, @Param("lastOrderId") Long lastOrderId);

}
