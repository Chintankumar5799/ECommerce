# Payment Module: Exhaustive Code Walkthrough & System Design Guide

This guide provides an exhaustive, method-by-method analysis of the Payment integration infrastructure in the E-Commerce backend. For every single class and method, we document:
1. **Why it is needed** (Core purpose & architectural role)
2. **What happens if it is not present** (Errors, security risks, system failures)
3. **What do we write inside it** (Step-by-step logic and code flow)

---

## Table of Contents
1. [com.ecommerce.demo.payment.config.StripeConfig](#stripeconfig)
2. [com.ecommerce.demo.payment.controller.PaymentController](#paymentcontroller)

---

## 1. StripeConfig.java

This configuration class initializes the external Stripe Java SDK with the API key loaded from application properties.

### 1.1 `init`
* **Signature:**
  ```java
  @PostConstruct
  public void init()
  ```
* **Why is it needed?**
  **Initialization Pattern:**
  We must configure the Stripe SDK with our secret key before making any Stripe API calls. Using `@PostConstruct` guarantees that this method runs exactly once *after* Spring injects properties (like `@Value("${stripe.api.key}")`), ensuring the SDK is configured before the application begins accepting payment requests.
* **What happens if it is not present?**
  Stripe SDK calls will throw `AuthenticationException` errors stating that no API key was provided.
* **What do we write inside it?**
  Set the SDK's static key variable:
  ```java
  Stripe.apiKey = apiKey;
  ```

---

## 2. PaymentController.java

Exposes payment processing REST APIs under `/api/payment` using the Stripe SDK.

### 2.1 Constructor
* **Signature:**
  ```java
  PaymentController(OrderService orderService)
  ```
* **Why is it needed?**
  Injects the `OrderService` dependency.
* **What happens if it is not present?**
  Boot failure or runtime `NullPointerException`s when hitting checkout APIs.
* **What do we write inside it?**
  Assign the injected service instance to the controller's private service field.

### 2.2 `createPaymentIntent`
* **Signature:**
  ```java
  @PostMapping("/create-payment-intent")
  public ResponseEntity<Map<String, Object>> createPaymentIntent(@RequestBody Map<String, Object> data,
          @AuthenticationPrincipal CustomUserPrincipal principal) throws StripeException
  ```
* **Why is it needed?**
  Exposes the HTTP endpoint `POST /api/payment/create-payment-intent` which initiates the payment flow:
  1. Frontend submits the target order amount.
  2. The backend talks to Stripe servers via the SDK to create a **PaymentIntent**.
  3. Stripe returns a **Client Secret** token.
  4. The backend returns this client secret to the frontend.
  5. The frontend client uses the secret to present the Stripe Credit Card input element directly to the customer, keeping the backend out of PCI compliance scope.
* **What happens if it is not present?**
  The frontend cannot configure Stripe payment forms, blocking card checkouts.
* **What do we write inside it?**
  1. Retrieve transaction cost: `Long amount = Long.parseLong(data.get("amount").toString());`.
  2. Build Stripe parameters:
     ```java
     PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
             .setAmount(amount)
             .setCurrency("usd")
             .build();
     ```
  3. Create the payment intent via Stripe: `PaymentIntent intent = PaymentIntent.create(params);`.
  4. If payment intent status is already resolved to succeeded, perform cart checkout checks.
  5. Map details into a response map: `"clientSecret" -> intent.getClientSecret()`, `"amount" -> amount`.
  6. Return response inside `ResponseEntity.ok(response)`.
  7. Catch `StripeException` and map to HTTP `502 Bad Gateway` status with custom error response JSON.

### 2.3 `payWithCard`
* **Signature:**
  ```java
  @PostMapping("/pay")
  public ResponseEntity<Map<String, Object>> payWithCard(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestBody Map<String, Object> data) throws StripeException
  ```
* **Why is it needed?**
  Exposes `POST /api/payment/pay` to charge customer profiles on the server side using saved payment method IDs (supporting fast checkouts).
* **What happens if it is not present?**
  We cannot run one-click checkouts using saved payment methods.
* **What do we write inside it?**
  1. Validate payload fields: verify `paymentMethodId` and `customerId` are present. If missing, return HTTP `400 Bad Request` with details.
  2. Parse variables: `paymentMethodId`, `amount`, and `customerId`.
  3. Construct the payment intent parameters, set `.setConfirm(true)` to authorize the charge immediately, and configure automatic payment methods.
  4. Create and confirm the charge: `PaymentIntent paymentIntent = PaymentIntent.create(params);`.
  5. Return response containing payment state: `ResponseEntity.ok(Map.of("status", paymentIntent.getStatus()));`.
  6. Catch `StripeException` and return HTTP `502 Bad Gateway`.
  7. Catch generic exceptions and return HTTP `500 Internal Server Error`.
