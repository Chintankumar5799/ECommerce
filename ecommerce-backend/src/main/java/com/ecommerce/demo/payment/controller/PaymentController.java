package com.ecommerce.demo.payment.controller;

import com.ecommerce.demo.auth.dto.CustomUserPrincipal;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.order.controller.OrderController;
import com.ecommerce.demo.order.service.OrderService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import com.stripe.exception.StripeException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.net.Webhook;
import com.stripe.param.PaymentIntentCreateParams;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/payment")
public class PaymentController {

	// Inject Webhook signing secret config in application.properties
	@Value("${stripe.webhook.secret}")
	private String endpointSecret;

	private final OrderService orderService;

	@Autowired
	private UserRepository userRepository;

	PaymentController(OrderService orderService, UserRepository userRepository) {
		this.orderService = orderService;
		this.userRepository = userRepository;
	}

	private final static Logger log = LoggerFactory.getLogger(PaymentController.class);

	@PostMapping("/create-payment-intent")
	public ResponseEntity<Map<String, Object>> createPaymentIntent(@RequestBody Map<String, Object> data,
			@AuthenticationPrincipal CustomUserPrincipal principal)
			throws StripeException {

		try {
			if (data == null || !data.containsKey("amount") || data.get("amount") == null) {
				log.warn("Payment intent request missing amount.");
				return ResponseEntity.badRequest().body(Map.of("error", "amount is required"));
			}

			long amount;
			try {
				amount = Long.parseLong(data.get("amount").toString());
				if (amount <= 0) {
					return ResponseEntity.badRequest().body(Map.of("error", "amount must be greater than 0"));
				}
			} catch (NumberFormatException e) {
				return ResponseEntity.badRequest().body(Map.of("error", "amount must be a valid numeric value"));
			}

			log.info("Get Payment intent for amount: {}", amount);
			PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
					.setAmount(amount)
					.setCurrency("usd")
					.build();

			PaymentIntent intent = PaymentIntent.create(params);

			Map<String, Object> response = new HashMap<>();
			response.put("clientSecret", intent.getClientSecret());
			response.put("amount", amount);
			return ResponseEntity.ok(response);

		} catch (StripeException e) {
			log.error("StripeException: {}", e.getMessage());
			return ResponseEntity.status(502).body(Map.of("error",
					"Payment service temporarily unavailable."));
		}
	}

	@PostMapping("/pay")
	public ResponseEntity<Map<String, Object>> payWithCard(@AuthenticationPrincipal CustomUserPrincipal principal,
			@RequestBody Map<String, Object> data)
			throws StripeException {

		try {
			if (data == null) {
				return ResponseEntity.badRequest().body(Map.of("error", "Request body cannot be empty"));
			}
			if (!data.containsKey("paymentMethodId") || data.get("paymentMethodId") == null
					|| data.get("paymentMethodId").toString().trim().isEmpty()) {
				return ResponseEntity.badRequest().body(Map.of("error", "paymentMethodId is required"));
			}
			if (!data.containsKey("amount") || data.get("amount") == null) {
				return ResponseEntity.badRequest().body(Map.of("error", "amount is required"));
			}

			User user = userRepository.findById(principal.getUserId())
					.orElseThrow(() -> new RuntimeException("User not found"));

			String customerId = user.getStripeCustomerId();
			if (customerId == null || customerId.trim().isEmpty()) {
				log.info("Creating new Stripe Customer for user email: {}", user.getEmail());
				com.stripe.param.CustomerCreateParams customerParams = com.stripe.param.CustomerCreateParams.builder()
						.setEmail(user.getEmail())
						.build();

				com.stripe.model.Customer stripeCustomer = com.stripe.model.Customer.create(customerParams);
				customerId = stripeCustomer.getId();

				user.setStripeCustomerId(customerId);
				userRepository.save(user);
			}

			String paymentMethodId = data.get("paymentMethodId").toString();

			long amount;
			try {
				amount = Long.parseLong(data.get("amount").toString());
				if (amount <= 0) {
					return ResponseEntity.badRequest().body(Map.of("error", "amount must be greater than 0"));
				}
			} catch (NumberFormatException e) {
				return ResponseEntity.badRequest().body(Map.of("error", "amount must be a valid numeric value"));
			}

			log.info("Pay amount: {} for customer: {}", amount, customerId);
			// Create PaymentIntent and confirm immediately
			PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
					.setAmount(amount)
					.setCurrency("usd")
					.setPaymentMethod(paymentMethodId)
					.setCustomer(customerId)
					.setConfirm(true) // confirms immediately
					.setAutomaticPaymentMethods(PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
							.setEnabled(true)
							.setAllowRedirects(PaymentIntentCreateParams.AutomaticPaymentMethods.AllowRedirects.NEVER)
							.build())
					.build();

			String idempotencyKey = data.containsKey("idempotencyKey") && data.get("idempotencyKey") != null
					? data.get("idempotencyKey").toString()
					: java.util.UUID.randomUUID().toString();

			com.stripe.net.RequestOptions requestOptions = com.stripe.net.RequestOptions.builder()
					.setIdempotencyKey(idempotencyKey)
					.build();

			PaymentIntent paymentIntent = PaymentIntent.create(params, requestOptions);
			log.info("Payment confirmed successfully for userId: {}", principal.getUserId());

			return ResponseEntity.ok(Map.of("status", paymentIntent.getStatus()));
		}

		catch (StripeException e) {
			log.error("Payment failed: {}", e.getMessage());
			return ResponseEntity.status(502).body(Map.of("error",
					"Payment service temporarily unavailable: " + e.getMessage()));

		}

		catch (Exception e) {
			log.error("Unexpected error during Payment: {}", e.getMessage());
			return ResponseEntity.status(500).body(Map.of("error",
					"Service temporarily unavailable: " + e.getMessage()));

		}

		// Map<String, Object> response = new HashMap<>();
		// response.put("status", paymentIntent.getStatus());
		// response.put("id", paymentIntent.getId());

		// return ResponseEntity.ok(response);
	}

	@PostMapping("/webhook")
	public ResponseEntity<String> handleStripeWebhook(@RequestBody String payLoad,
			@RequestHeader("Stripe-Signature") String sigHeader) {
		Event event;
		try {
			// 1. verify Stripe Signature
			event = Webhook.constructEvent(
					payLoad,
					sigHeader,
					endpointSecret);
		} catch (Exception e) {
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Invalid signature: " + e.getMessage());
		}

		// 2. Deserialize event payload
		EventDataObjectDeserializer dataObjectDeserializer = event.getDataObjectDeserializer();
		if (!dataObjectDeserializer.getObject().isPresent()) {
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Failed deserialization");
		}

		// 3. Handle target event types
		switch (event.getType()) {
			case "payment_intent.succeeded":
				PaymentIntent paymentIntent = (PaymentIntent) dataObjectDeserializer.getObject().get();
				// Retrieve metadata populated during creation
				String userIdStr = paymentIntent.getMetadata().get("userId");
				String orderIdStr = paymentIntent.getMetadata().get("orderId");
				if (userIdStr == null || orderIdStr == null) {
					log.error("Missing metadata in payment intent: {}", paymentIntent);
					return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Missing metadata");
				}
				Long userId = Long.parseLong(userIdStr);
				Long orderId = Long.parseLong(orderIdStr);
				// Update order status to PAID and save transaction
				orderService.updatePaymentStatus(orderId, paymentIntent.getId());
				log.info("Order {} updated to PAID for userId: {}", orderId, userId);
				break;
			case "payment_intent.payment_failed":
				PaymentIntent failedIntent = (PaymentIntent) dataObjectDeserializer.getObject().get();
				String fUserIdStr = failedIntent.getMetadata().get("userId");
				String fOrderIdStr = failedIntent.getMetadata().get("orderId");
				if (fUserIdStr == null || fOrderIdStr == null) {
					log.error("Missing metadata in payment failed intent: {}", failedIntent);
					return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("Missing metadata");
				}
				Long fOrderId = Long.parseLong(fOrderIdStr);
				orderService.markPaymentFailed(fOrderId, failedIntent.getId());
				log.info("Order {} updated to FAILED for userId: {}", fOrderId, fUserIdStr);
				break;
			default:
				log.info("Received unhandled event type: {}", event.getType());
		}

		return ResponseEntity.ok("Webhook received successfully");
	}

	public void paymentFlowIsUp() {
		System.out.println("Strserver is running... ");
	}
}