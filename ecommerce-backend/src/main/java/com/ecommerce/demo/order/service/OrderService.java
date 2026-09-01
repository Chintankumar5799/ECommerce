package com.ecommerce.demo.order.service;

import java.nio.file.AccessDeniedException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ecommerce.demo.auth.entity.Address;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.cart.entity.Cart;
import com.ecommerce.demo.cart.entity.CartStatus;
import com.ecommerce.demo.cart.repository.CartRepository;
import com.ecommerce.demo.category.entity.Product;
import com.ecommerce.demo.category.entity.ProductVariants;
import com.ecommerce.demo.category.repository.ProductRepository;
import com.ecommerce.demo.category.repository.ProductVariantsRepository;
import com.ecommerce.demo.exception.EmailNotVerifiedException;
import com.ecommerce.demo.exception.ResourceNotFoundException;
import com.ecommerce.demo.order.dto.OrderItemResponse;
import com.ecommerce.demo.order.dto.OrderResponse;
import com.ecommerce.demo.order.entity.Order;
import com.ecommerce.demo.order.entity.OrderItem;
import com.ecommerce.demo.order.entity.OrderStatus;
import com.ecommerce.demo.order.entity.PaymentMethod;
import com.ecommerce.demo.order.entity.PaymentStatus;
import com.ecommerce.demo.order.event.OrderCancelledEvent;
import com.ecommerce.demo.order.event.OrderPlacedEvent;
import com.ecommerce.demo.order.repository.OrderItemRepository;
import com.ecommerce.demo.order.repository.OrderRepository;
import com.ecommerce.demo.payment.entity.PaymentTransaction;
import com.ecommerce.demo.payment.repository.PaymentTransactionRepository;

@Service
public class OrderService {

	private final CartRepository cartRepository;
	private final ProductVariantsRepository productVariantsRepository;
	private final OrderRepository orderRepository;
	private final OrderItemRepository orderItemRepository;
	private final UserRepository userRepository;
	private final ApplicationEventPublisher eventPublisher;
	private final PaymentTransactionRepository paymentTransactionRepository;

	private final static Logger log = LoggerFactory.getLogger(OrderService.class);

	public OrderService(CartRepository cartRepository, ProductVariantsRepository productVariantsRepository,
			OrderRepository orderRepository, OrderItemRepository orderItemRepository, UserRepository userRepository,
			ApplicationEventPublisher eventPublisher, PaymentTransactionRepository paymentTransactionRepository) {
		this.cartRepository = cartRepository;
		this.productVariantsRepository = productVariantsRepository;
		this.orderRepository = orderRepository;
		this.orderItemRepository = orderItemRepository;
		this.userRepository = userRepository;
		this.eventPublisher = eventPublisher;
		this.paymentTransactionRepository = paymentTransactionRepository;
	}

	@org.springframework.transaction.annotation.Transactional
	public void createOrderFromCart(Long userId, String id, PaymentMethod paymentMethod) {

		User user = userRepository.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found with id :" + userId));

		if (!user.isEmailVerified()) {
			log.warn("Attempt to place order by unverified user ID: {}", userId);
			throw new EmailNotVerifiedException(
					"Your email address is not verified. Pleqase verify your email before placing an order.");
		}

		List<Cart> items = cartRepository.findAllByUserIdAndStatus(userId, CartStatus.CART);
		Long subTotal = 0L;
		Long baseSubTotal = 0L;

		log.info("create order from cart with payment intent id: {} ", id);

		// 2. Prevent creating orders for empty carts
		if (items.isEmpty()) {
			throw new ResourceNotFoundException("Your cart is empty. Add items before placing an order.");
		}

		// 3. Create and save the parent Order first (so order has an ID for order
		// items)
		Order order = new Order();
		order.setUser(user);
		order.setOrderStatus(OrderStatus.PLACED); // PLACED, SHIPPED, DELIVERED
		order.setPaymentStatus(PaymentStatus.PAID); // PAID, FAILED, PENDING

		Address shippingAddress = user.getAddress().stream()
				.filter(Address::isDefault)
				.findFirst()
				.orElseGet(() -> user.getAddress().isEmpty() ? null : user.getAddress().get(0));
		if (shippingAddress != null) {
			order.setAddress(shippingAddress.toString());
		} else {
			order.setAddress("Customer Address");
		}
		order.setTotalAmount(0L);
		order.setTaxAmount(0L);
		order.setDiscountAmount(0L);
		order.setShippingCharge(0L);
		order = orderRepository.save(order);

		PaymentTransaction transaction = new PaymentTransaction();
		transaction.setOrder(order);
		transaction.setStripePaymentIntentId(id);
		transaction.setAmount(order.getTotalAmount());
		transaction.setPaymentMethod(paymentMethod);
		transaction.setStatus(PaymentStatus.PENDING);
		transaction.setCurrency("usd");

		paymentTransactionRepository.save(transaction);

		log.info("Order details is saved in Database.");

		List<OrderItem> orderItemList = new ArrayList<>();
		for (Cart c : items) {
			OrderItem orderItem = new OrderItem();
			orderItem.setProductVariantName(c.getVariant().getProduct().getProductName());

			ProductVariants variant = c.getVariant();
			long newStock = variant.getQuantity() - c.getQuantity();
			if (newStock < 0) {
				throw new ResourceNotFoundException("Not Enough stock " + variant.getProduct().getProductName());
			}

			variant.setQuantity(newStock);

			Product product = new Product();

			product.setId(c.getVariant().getProduct().getId());

			c.getVariant().getProduct();
			orderItem.setProduct(product);
			orderItem.setVariant(variant);
			orderItem.setQuantity(c.getQuantity());
			orderItem.setOrder(order);

			Long unitPrice = c.getVariant().getOfferPrice();
			if (unitPrice == null || unitPrice == 0) {
				unitPrice = c.getVariant().getPrice();
			}

			variant.setQuantity(newStock);
			Long totalItemPrice = c.getQuantity() * unitPrice;
			orderItem.setTotalPrice(totalItemPrice);
			orderItem.setPrice(unitPrice);

			subTotal += totalItemPrice;

			Long originalPrice = c.getVariant().getPrice();
			if (originalPrice == null) {
				originalPrice = unitPrice;
			}
			baseSubTotal += c.getQuantity() * originalPrice;
			orderItemList.add(orderItem);
		}
		orderItemRepository.saveAll(orderItemList);

		Long discountAmount = baseSubTotal - subTotal;
		Long shippingCharge = (long) (subTotal * 0.01);
		Long taxAmount = (long) (subTotal * 0.03);
		Long grandTotal = subTotal + shippingCharge + taxAmount;

		order.setTotalAmount(grandTotal);
		log.info("Total price {} , Shipping charge {}", order.getTotalAmount(), order.getTaxAmount());
		order.setDiscountAmount(discountAmount); // actually it is diff of all product to actual to orderprice
		order.setShippingCharge(shippingCharge);
		order.setTaxAmount(taxAmount);
		orderRepository.save(order);

		// Public event after order is saved
		eventPublisher.publishEvent(new OrderPlacedEvent(order.getId(), user.getEmail()));
		cartRepository.deleteAll(items);

	}

	// public void newOrder() {
	//
	// Order order=new Order();
	// order.setUserId(30L);
	// order.setAddress("sjknfjsncs");
	// order.setDiscountAmount(30L);
	//// order.setItems(new ArrayList<>(List.of("ANC","DFF")));
	// order.setPaymentMethod("CARD");
	// order.setPaymentStatus("PAID");
	// order.setOrderStatus("PLACED");
	// order.setShippingCharge(null);
	// order.setTaxAmount(30L);
	// order.setTotalAmount(30000L);
	// order.setTransactionId("EIDJa0912485nakjdn");
	//
	// orderRepository.save(order);
	// }

	@Transactional(readOnly = true)
	public List<OrderResponse> orderHistory(Long userId, Long lastOrderId) {
		List<Order> orderList = orderRepository.getNextPage(userId, lastOrderId);
		List<OrderResponse> orderResponseList = new ArrayList<>();

		log.info("Order id is found for {} ", orderList);

		if (orderList.isEmpty()) {
			log.info("No order history found for userId: {}", userId);
		}

		for (Order order : orderList) {
			OrderResponse orderResponse = new OrderResponse();
			orderResponse.setId(order.getId());
			orderResponse.setAddress(order.getAddress());
			orderResponse.setOrderStatus(order.getOrderStatus() != null ? order.getOrderStatus().name() : null);
			String paymentMethod = null;
			String transactionId = null;
			if (order.getPaymentTransactions() != null && !order.getPaymentTransactions().isEmpty()) {
				com.ecommerce.demo.payment.entity.PaymentTransaction pt = order.getPaymentTransactions().get(order.getPaymentTransactions().size() - 1);
				paymentMethod = pt.getPaymentMethod() != null ? pt.getPaymentMethod().name() : null;
				transactionId = pt.getStripePaymentIntentId();
			}
			orderResponse.setPaymentMethod(paymentMethod);
			orderResponse.setPaymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus().name() : null);
			orderResponse.setTotalAmount(order.getTotalAmount());
			orderResponse.setTransactionId(transactionId);

			orderResponse.setDiscountAmount(order.getDiscountAmount());
			orderResponse.setShippingCharge(order.getShippingCharge());
			orderResponse.setTaxAmount(order.getTaxAmount());
			orderResponse.setCreatedAt(order.getCreatedAt());
			orderResponseList.add(orderResponse);

		}

		return orderResponseList;
	}

	public List<OrderItemResponse> orderHistoryByOrderId(Long userId, Long orderId) {

		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

		if (!order.getUser().getId().equals(userId)) {
			throw new ResourceNotFoundException("Order not found with id: " + orderId);
			// Don't say "not your order" — that reveals the order exists (security
			// risk)
		}

		List<OrderItem> orderItems = orderItemRepository.findByOrderId(orderId);
		List<OrderItemResponse> orderItemResponseList = new ArrayList<>();
		log.info("Got details for orderId {}", orderId);

		for (OrderItem orderItem : orderItems) {
			OrderItemResponse orderResponse = new OrderItemResponse();
			orderResponse.setId(orderItem.getId());
			orderResponse.setPrice(orderItem.getPrice());
			orderResponse.setProductId(orderItem.getProduct().getId());
			orderResponse.setProductVariantName(orderItem.getProductVariantName());
			orderResponse.setQuantity(orderItem.getQuantity());
			orderResponse.setTotalPrice(orderItem.getTotalPrice());
			orderResponse.setVariantId(orderItem.getVariant().getVariantId());

			orderItemResponseList.add(orderResponse);
		}
		return orderItemResponseList;
	}

	public OrderResponse orderStatus(Long orderId, String orderStatus) {
		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("No order found"));

		OrderStatus newStatus = OrderStatus.valueOf(orderStatus.toUpperCase());
		OrderStatus currentStatus = order.getOrderStatus();

		// Validate transition
		if (currentStatus == OrderStatus.DELIVERED) {
			throw new IllegalStateException("Cannot change status of a delivered order");
		}
		if (currentStatus == OrderStatus.CANCELLED) {
			throw new IllegalStateException("Cannot change status of a cancelled order");
		}

		// Allowed transitions

		if (currentStatus == OrderStatus.PLACED) {
			if (newStatus != OrderStatus.SHIPPED && newStatus != OrderStatus.CANCELLED) {
				throw new IllegalStateException("Invalid status transition from PLACED to " + newStatus);
			}
		}

		if (currentStatus == OrderStatus.SHIPPED) {
			if (newStatus != OrderStatus.DELIVERED && newStatus != OrderStatus.CANCELLED) {
				throw new IllegalStateException("Invalid status transition from SHIPPED to " + newStatus);
			}

		}

		order.setOrderStatus(newStatus);
		orderRepository.save(order);

		// order.setOrderStatus(OrderStatus.valueOf(orderStatus.toUpperCase()));
		// orderRepository.save(order);
		log.info("Order status is saved in {}", orderStatus);

		OrderResponse orderResponse = new OrderResponse();
		orderResponse.setOrderStatus(order.getOrderStatus() != null ? order.getOrderStatus().name() : null);
		orderResponse.setCreatedAt(order.getCreatedAt());

		return orderResponse;
	}

	@Transactional(readOnly = true)
	public List<OrderResponse> slowReport(String keyword, org.springframework.data.domain.Pageable pageable) {
		List<Order> orderList = orderRepository.findSlowReportByAddress(keyword, pageable);
		List<OrderResponse> orderResponseList = new ArrayList<>();

		for (Order order : orderList) {
			OrderResponse orderResponse = new OrderResponse();
			orderResponse.setAddress(order.getAddress());
			orderResponse.setOrderStatus(order.getOrderStatus() != null ? order.getOrderStatus().name() : null);
			orderResponse.setPaymentStatus(order.getPaymentStatus() != null ? order.getPaymentStatus().name() : null);
			orderResponse.setTotalAmount(order.getTotalAmount());

			orderResponseList.add(orderResponse);
		}

		return orderResponseList;
	}

	@Transactional
	public void cancelOrder(Long userId, Long orderId) throws AccessDeniedException {
		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + orderId));

		if (!order.getUser().getId().equals(userId)) {
			throw new AccessDeniedException("You do not have permission to cancel this order.");
		}

		if (order.getOrderStatus() == OrderStatus.CANCELLED || order.getOrderStatus() == OrderStatus.DELIVERED) {
			throw new IllegalStateException("Order cannot be cancelled");
		}

		for (OrderItem item : order.getItems()) {
			ProductVariants variant = item.getVariant();
			if (variant != null) {
				variant.setQuantity(variant.getQuantity() + item.getQuantity());
				productVariantsRepository.save(variant);
			}
		}
		order.setOrderStatus(OrderStatus.CANCELLED);

		if (order.getPaymentStatus() == PaymentStatus.PAID) {
			order.setPaymentStatus(PaymentStatus.REFUND_PENDING);

			// Publish event for async handler
			String transactionId = null;
			if (order.getPaymentTransactions() != null && !order.getPaymentTransactions().isEmpty()) {
				transactionId = order.getPaymentTransactions().get(order.getPaymentTransactions().size() - 1).getStripePaymentIntentId();
			}
			eventPublisher.publishEvent(new OrderCancelledEvent(order.getId(), transactionId));
		}

		orderRepository.save(order);
	}

	@Transactional
	public void updatePaymentStatus(Long orderId, String paymentIntentId) {
		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("Order not found"));

		// Idempotency Guard: Skip if already processed
		if (order.getPaymentStatus() == PaymentStatus.PAID) {
			log.info("Webhook duplicate skipped: Order {} is already marked as PAID.", orderId);
			return;
		}

		PaymentTransaction transaction = paymentTransactionRepository.findByStripePaymentIntentId(paymentIntentId)
				.orElseThrow(
						() -> new ResourceNotFoundException("Transaction not found"));

		transaction.setStatus(PaymentStatus.PAID);
		order.setPaymentStatus(PaymentStatus.PAID);

		orderRepository.save(order);
		paymentTransactionRepository.save(transaction);
	}

	@Transactional
	public void markPaymentFailed(Long orderId, String paymentIntentId) {
		Order order = orderRepository.findById(orderId)
				.orElseThrow(() -> new ResourceNotFoundException("Order not found"));

		// Idempotency Guard
		if (order.getPaymentStatus() == PaymentStatus.FAILED) {
			log.info("Webhook duplicate skipped: Order {} is already marked as FAILED.", orderId);
			return;
		}

		PaymentTransaction transaction = paymentTransactionRepository.findByStripePaymentIntentId(paymentIntentId)
				.orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));

		transaction.setStatus(PaymentStatus.FAILED);
		order.setPaymentStatus(PaymentStatus.FAILED);

		orderRepository.save(order);
		paymentTransactionRepository.save(transaction);
	}
}
