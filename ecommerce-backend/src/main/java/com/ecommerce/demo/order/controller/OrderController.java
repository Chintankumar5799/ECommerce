package com.ecommerce.demo.order.controller;

import java.nio.file.AccessDeniedException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.demo.auth.dto.CustomUserPrincipal;
import com.ecommerce.demo.exception.ResourceNotFoundException;
import com.ecommerce.demo.order.dto.OrderItemResponse;
import com.ecommerce.demo.order.dto.OrderResponse;
import com.ecommerce.demo.order.entity.Order;
import com.ecommerce.demo.order.entity.PaymentMethod;
import com.ecommerce.demo.order.repository.OrderRepository;
import com.ecommerce.demo.order.service.InvoiceService;
import com.ecommerce.demo.order.service.OrderService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import io.github.resilience4j.retry.annotation.Retry;

@RestController
@RequestMapping("/api/order")
public class OrderController {

	private final OrderService orderService;
	private final InvoiceService invoiceService;
	private final OrderRepository orderRepository;

	public OrderController(OrderService orderService, InvoiceService invoiceService, OrderRepository orderRepository) {
		this.orderService = orderService;
		this.invoiceService = invoiceService;
		this.orderRepository = orderRepository;
	}

	private final static Logger log = LoggerFactory.getLogger(OrderController.class);

	@PostMapping("/v1/confirm")
	public ResponseEntity<?> confirmFinalOrder(@AuthenticationPrincipal CustomUserPrincipal principal,
			@RequestParam String paymentIntentId,
			@RequestParam(defaultValue = "CARD") PaymentMethod paymentMethod) {

		Long userId = principal.getUserId();
		log.info("Order is geeting confirmed for userId {}", userId);
		orderService.createOrderFromCart(userId, paymentIntentId, paymentMethod);
		return ResponseEntity.ok("Order Officially Confirmed!");
	}

	@GetMapping("/v1/orderHistory")
	public ResponseEntity<List<OrderResponse>> orderHistory(@AuthenticationPrincipal CustomUserPrincipal principal,
			@RequestParam(defaultValue = "9223372036854775807") Long lastOrderId) {

		Long userId = principal.getUserId();
		log.info("Order history for {}", userId);

		// Pageable pageable = PageRequest.of(lastOrderId, size,
		// Sort.by("createdOn").descending());
		List<OrderResponse> orderList = orderService.orderHistory(userId, lastOrderId);
		return ResponseEntity.status(HttpStatus.OK).body(orderList);
	}

	@GetMapping("/v1/orderHistory/orderId")
	public ResponseEntity<List<OrderItemResponse>> orderHistoryByOrderId(
			@AuthenticationPrincipal CustomUserPrincipal principal,
			@RequestParam Long orderId) {

		Long userId = principal.getUserId();
		log.info("Order history for orderId {} ", orderId);
		List<OrderItemResponse> orderList = orderService.orderHistoryByOrderId(userId, orderId);
		return ResponseEntity.ok(orderList);
	}

	@PutMapping("/v1/orderStatus")
	@PreAuthorize("hasRole('ADMIN')")
	public ResponseEntity<String> orderStatus(@RequestParam Long orderId, @RequestParam String orderStatus) {
		log.info("Change order status for orderId {} ", orderId);
		OrderResponse updatedStatus = orderService.orderStatus(orderId, orderStatus);
		return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body("Your Status has been updated to" + updatedStatus.getOrderStatus());
	}

	@PostMapping("v1/cancel")
	public ResponseEntity<?> cancelOrder(@AuthenticationPrincipal CustomUserPrincipal principal,
			@RequestParam Long orderId) throws AccessDeniedException {
		orderService.cancelOrder(principal.getUserId(), orderId);
		return ResponseEntity.ok("Order Cancelled Successfully");
	}
	// @PostMapping("/newOrder")
	// public ResponseEntity<?> confirmFinalOrder() {
	// orderService.newOrder();
	// return null;
	// }

	@GetMapping("/v1/{orderId}/invoice")
	public ResponseEntity<byte[]> downloadInvoice(
			@AuthenticationPrincipal CustomUserPrincipal principal,
			@PathVariable Long orderId) throws Exception {
		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("Order not found"));
		// Security Check: Only the order owner (or an admin) can download the invoice
		if (!order.getUser().getId().equals(principal.getUserId())) {
			throw new org.springframework.security.access.AccessDeniedException("Unauthorized access to this invoice.");
		}
		byte[] pdfBytes = invoiceService.generateInvoicePdf(order);
		org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
		headers.setContentType(org.springframework.http.MediaType.APPLICATION_PDF);
		headers.setContentDispositionFormData("attachment", "invoice-" + orderId + ".pdf");
		return ResponseEntity.ok()
				.headers(headers)
				.body(pdfBytes);
	}

	// INTENTIONALLY SLOW QUERY ENDPOINT FOR DB PRACTICE
	@GetMapping("/v1/slow-report")
	@Retry(name = "dbRetry")
	public ResponseEntity<?> slowReportByAddress(@RequestParam String keyword) {
		log.info("Running intentionally slow query for keyword: {}", keyword);
		// This will trigger a Sequential Scan
		Pageable pageable = PageRequest.of(0, 10);
		List<OrderResponse> result = orderService.slowReport(keyword, pageable);
		return ResponseEntity.ok(result);
	}

}
