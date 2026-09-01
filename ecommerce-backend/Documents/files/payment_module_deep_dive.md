# 💳 Stripe Payment Module — Complete Deep Dive

> This document covers every API in the Payment module, answers every question you asked, explains all Stripe SDK objects used, and lists what's remaining to make this module production-ready.

---

## Table of Contents

1. [Database Schema & Entity Relationships](#1-database-schema--entity-relationships)
2. [Endpoint 1: `POST /create-payment-intent` — Initialize a Payment](#2-endpoint-1-post-create-payment-intent--initialize-a-payment)
3. [Endpoint 2: `POST /pay` — Charge a Saved Card Directly](#3-endpoint-2-post-pay--charge-a-saved-card-directly)
4. [Endpoint Difference: `/create-payment-intent` vs. `/pay`](#4-endpoint-difference-create-payment-intent-vs-pay)
5. [Endpoint 3: `POST /webhook` — Stripe Event Listener](#5-endpoint-3-post-webhook--stripe-event-listener)
6. [Production-Readiness: What's Implemented & What's Missing](#6-production-readiness-whats-implemented--whats-missing)

---

## 1. Database Schema & Entity Relationships

The Payment module now has its own dedicated `payment_transactions` table. The `orders` table retains only `payment_status` for quick status checks, while all detailed payment data lives in the new table.

```
┌─────────────────────────────────────────────────────────────────────┐
│                  payment_transactions TABLE                          │
├──────────────────────────┬──────────────────┬───────────────────────┤
│ Column                   │ Type             │ Notes                 │
├──────────────────────────┼──────────────────┼───────────────────────┤
│ id                       │ BIGINT (PK)      │ Auto-generated        │
│ order_id                 │ BIGINT (FK)      │ Links to orders table │
│ stripe_payment_intent_id │ VARCHAR (UNIQUE) │ e.g., pi_3abc123...   │
│ stripe_refund_id         │ VARCHAR          │ e.g., re_3xyz...      │
│ amount                   │ BIGINT           │ Amount in cents       │
│ currency                 │ VARCHAR          │ e.g., "usd"           │
│ status                   │ VARCHAR (ENUM)   │ PENDING/PAID/FAILED/  │
│                          │                  │ REFUNDED/REFUND_FAILED│
│ payment_method           │ VARCHAR (ENUM)   │ CARD/UPI/COD          │
│ failure_reason           │ VARCHAR          │ Stripe error message  │
│ created_at / updated_at  │ TIMESTAMP        │ From BaseEntity       │
└──────────────────────────┴──────────────────┴───────────────────────┘

┌─────────────────────────────────────────────────────────────────────┐
│                     users TABLE (new column)                         │
├──────────────────────────┬──────────────────┬───────────────────────┤
│ stripe_customer_id       │ VARCHAR (UNIQUE) │ e.g., cus_H1a...      │
└──────────────────────────┴──────────────────┴───────────────────────┘
```

### Entity Relationships

```
┌──────────────────┐       ┌──────────────┐  1 : N  ┌─────────────────────┐
│   User           │ 1 : N │    Order     │◄────────│  PaymentTransaction │
│  (id)            │◄──────│  (user_id)   │         │  (order_id)         │
│  (stripe_cust_id)│       │  (pay_status)│         │  (stripe_pi_id) ────┼──► Stripe API
│                  │       │              │         │  (stripe_refund_id) │
└──────────────────┘       └──────────────┘         │  (status, amount,   │
                                                    │   currency, method) │
                                                    └─────────────────────┘
```

> [!NOTE]
> The `stripe_payment_intent_id` in `payment_transactions` is the Stripe `PaymentIntent.id` (e.g., `pi_3abc123...`). Multiple payment attempts per order are supported. The `stripe_customer_id` on `users` eliminates the need for the frontend to pass it.

---

## 2. Endpoint 1: `POST /create-payment-intent` — Initialize a Payment

### Controller: `createPaymentIntent()`

```
Client Request
    │
    │  POST /api/payment/create-payment-intent
    │  Header: Authorization: Bearer <JWT>
    │  Body: { "amount": 1050 }
    ▼
┌──────────────────────────────────────────────────────────┐
│                     PaymentController                    │
│                                                          │
│  @RequestBody Map<String,Object> data                    │
│  @AuthenticationPrincipal → principal (JWT decoded)      │
│                                                          │
│  → Validate: amount exists & is numeric & > 0           │
│  → Call Stripe SDK: PaymentIntent.create(params)         │
│                                                          │
│  Return: { clientSecret, amount }                        │
└──────────────────────────────────────────────────────────┘
```

---

### What is Inside `data` (Request Payload)?

The client sends a JSON body parsed into a Java `Map<String, Object>`:

| Key | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `amount` | Long | ✅ Yes | Amount in smallest currency unit. e.g. `$10.50` → send `1050` (cents). |

> [!IMPORTANT]
> Stripe always works in the **smallest currency unit**. For USD it is cents. Never send `10.50` — always send `1050`.

---

### Q: Why do we use `PaymentIntentCreateParams` and `PaymentIntent`?

**`PaymentIntentCreateParams`**: A builder object from the Stripe Java SDK used to **configure** the transaction before sending it to Stripe. Think of it as a form you fill out before submitting.

```java
PaymentIntentCreateParams params = PaymentIntentCreateParams.builder()
    .setAmount(amount)     // How much to charge
    .setCurrency("usd")    // Which currency
    .build();              // Build the final object
```

**`PaymentIntent`**: The actual Stripe transaction object returned after calling `.create(params)`. It has:
- A unique `id` (e.g., `pi_abc123...`) — this is stored as `transaction_id` in your orders table.
- A `clientSecret` — the token the frontend needs to complete the payment.
- A `status` — tracks the lifecycle: `requires_payment_method` → `requires_confirmation` → `succeeded`.

**Two-line mental model:**
```
PaymentIntentCreateParams → "Fill in your payment form"
PaymentIntent             → "Stripe gives you a receipt number"
```

---

### Q: We extracted `userId` in `createPaymentIntent` but never used it — why?

In the old code:
```java
if ("succeeded".equals(intent.getStatus())) {
    Long userId = principal.getUserId();
    // orderService.createOrderFromCart(userId, intent.getId()); ← commented out
}
```

**Why this is unreachable:**
- A freshly created `PaymentIntent` has status `requires_payment_method`, NOT `succeeded`.
- `succeeded` only happens after the frontend confirms the card details with Stripe directly.
- So this `if` block **never runs** at the time of intent creation.
- This dead code has been removed after the cleanup.

**The correct flow:**
```
Backend creates PaymentIntent  → status = "requires_payment_method"
Frontend confirms card on Stripe → status changes to "succeeded"
Frontend THEN calls: POST /api/order/v1/confirm?paymentIntentId=pi_abc123
Backend creates Order and stores the paymentIntentId
```

---

### Q: Is returning `clientSecret` in the HTTP response secure?

**Yes, it is 100% standard and intentional.**

The `clientSecret` is a short-lived, single-use token. It:
- **Can only be used** to confirm that one specific PaymentIntent.
- **Cannot be used** to create new charges, issue refunds, or perform any admin operations.
- Is **meant to be sent to the client** so the frontend Stripe SDK (Stripe.js / Stripe Elements) can complete card collection directly with Stripe's servers.

**Why this approach?**
- Your server never sees raw card numbers — the client submits cards directly to Stripe.
- This keeps your backend out of PCI-DSS compliance scope entirely.

---

### Full Flow: `POST /create-payment-intent`

```
Frontend                    Backend (Spring)                Stripe API
   │                               │                              │
   ├─── POST { amount: 1050 } ────►│                              │
   │                               ├─ Validate amount             │
   │                               ├─ Build PaymentIntentParams   │
   │                               ├─ PaymentIntent.create() ────►│
   │                               │◄─ Returns PaymentIntent obj ─┤
   │◄── { clientSecret, amount } ──┤   (status=requires_payment_  │
   │                               │    method, id=pi_abc123...)  │
   │                               │                              │
   ├─ Card details → Stripe ───────┼─────────────────────────────►│
   │  (via Stripe.js, NOT backend) │                              │
   │◄─ Stripe confirms payment ────┼──────────────────────────────┤
   │                               │                              │
   ├─ POST /order/v1/confirm ─────►│                              │
   │   ?paymentIntentId=pi_abc123  ├─ createOrderFromCart()       │
   │                               ├─ Publishes OrderPlacedEvent  │
   │◄─ "Order Officially Confirmed"┤                              │
```

---

## 3. Endpoint 2: `POST /pay` — Charge a Saved Card Directly

### Controller: `payWithCard()`

```
Client Request
    │
    │  POST /api/payment/pay
    │  Header: Authorization: Bearer <JWT>
    │  Body: { "paymentMethodId": "pm_...", "customerId": "cus_...", "amount": 1050 }
    ▼
┌──────────────────────────────────────────────────────────┐
│                     PaymentController                    │
│                                                          │
│  Validate: data not null                                 │
│  Validate: paymentMethodId not null/empty                │
│  Validate: customerId not null/empty                     │
│  Validate: amount exists, numeric, > 0                   │
│                                                          │
│  → Build PaymentIntentCreateParams with:                 │
│      .setConfirm(true)       ← Charge immediately        │
│      .setPaymentMethod(pm_.) ← Pre-tokenized card        │
│      .setCustomer(cus_...)   ← Saved Stripe customer     │
│      .setAllowRedirects(NEVER) ← Block 3DS redirects    │
│                                                          │
│  → PaymentIntent.create(params)                          │
│                                                          │
│  Return: { status: "succeeded" }                         │
└──────────────────────────────────────────────────────────┘
```

---

### What is Inside `data` (Request Payload)?

| Key | Type | Required | Description |
| :--- | :--- | :--- | :--- |
| `paymentMethodId` | String | ✅ Yes | Tokenized card reference from Stripe (e.g., `pm_1FSp...`). |
| `customerId` | String | ✅ Yes | Stripe Customer ID (e.g., `cus_H1a...`). The saved-card vault. |
| `amount` | Long | ✅ Yes | Amount in cents. |

---

### Full Flow: `POST /pay`

```
Frontend                    Backend (Spring)                Stripe API
   │                               │                              │
   ├─ POST { pm_id, amount } ─────►│                              │
   │                               ├─ Validate fields             │
   │                               ├─ Fetch User from DB          │
   │                               ├─ Lookup stripe_customer_id   │
   │                               │  (if null → create customer) │
   │                               ├─ Build params (.confirm=true)│
   │                               ├─ Build idempotency key       │
   │                               ├─ PaymentIntent.create() ────►│
   │                               │  (Stripe charges immediately)│
   │                               │◄─ Returns { status } ────────┤
   │◄── { status: "succeeded" } ───┤                              │
```

---

## 4. Endpoint Difference: `/create-payment-intent` vs. `/pay`

| Aspect | `/create-payment-intent` | `/pay` |
| :--- | :--- | :--- |
| **Pattern** | Client-Side Confirmation | Server-Side Direct Confirmation |
| **Who confirms payment** | Frontend (via Stripe.js) | Backend (via `.setConfirm(true)`) |
| **Needs saved card?** | No — user enters card fresh | Yes — needs `paymentMethodId` only |
| **Customer ID** | Not needed | Auto-fetched from `users.stripe_customer_id` |
| **When to use** | Default new-customer checkout | One-click checkout with saved card |
| **`clientSecret` returned?** | ✅ Yes — needed by frontend SDK | ❌ No — payment already confirmed on server |
| **Redirect Handling** | Client SDK handles 3DS | Blocked with `.setAllowRedirects(NEVER)` |
| **Idempotency** | ❌ Not yet | ✅ Uses `RequestOptions` with idempotency key |

---

## 5. Endpoint 3: `POST /webhook` — Stripe Event Listener

### Why Stripe Webhooks are Needed

When a user pays through `/create-payment-intent`, the payment confirmation happens on the frontend. If the user **closes their browser** or their **internet drops** after payment succeeds but before the frontend calls `/order/v1/confirm`, the payment is charged but no order is ever created in the DB.

**Stripe Webhooks solve this.** Stripe sends an HTTP POST directly to your server when any payment event occurs — bypassing the frontend entirely. This guarantees order state is always consistent.

```
Without Webhooks:
  Payment succeeds on Stripe → user closes browser → no /confirm called → Order never created ❌

With Webhooks:
  Payment succeeds on Stripe → Stripe calls /webhook → Backend creates/updates Order ✅
```

---

### Controller: `handleStripeWebhook()`

```
Stripe Server               PaymentController.handleStripeWebhook()
     │                                        │
     ├── POST { raw JSON event }              │
     │   Header: Stripe-Signature: t=...,    │
     │           v1=<HMAC-SHA256>            │
     │                                        │
     │                                        ├─ Step 1: Verify Signature
     │                                        │   Webhook.constructEvent(payload, sigHeader, secret)
     │                                        │   ❌ Mismatch → 400 Bad Request (reject spoofed calls)
     │                                        │
     │                                        ├─ Step 2: Deserialize Event
     │                                        │   event.getDataObjectDeserializer()
     │                                        │
     │                                        ├─ Step 3: Match Event Type
     │                                        │   "payment_intent.succeeded"
     │                                        │       → Idempotency check (skip if already PAID)
     │                                        │       → Extract metadata: userId, orderId
     │                                        │       → orderService.updatePaymentStatus(orderId, txnId)
     │                                        │       → Update Order & PaymentTransaction → PAID
     │                                        │
     │                                        │   "payment_intent.payment_failed"
     │                                        │       → Idempotency check (skip if already FAILED)
     │                                        │       → orderService.markPaymentFailed(orderId, txnId)
     │                                        │       → Update Order & PaymentTransaction → FAILED
     │                                        │
     │◄── 200 OK ("Webhook received") ────────┤
     │    (Must reply fast — Stripe retries   │
     │     if no response in 30 sec)          │
```

---

### Why Signature Verification is Mandatory

The `/webhook` endpoint is **public** (no JWT, no auth) — it is explicitly excluded from Spring Security's JWT filter via `permitAll()` in `SecurityConfig`. Without signature verification, anyone on the internet could `POST` fake payment events to your server and trigger free orders. The `Stripe-Signature` header contains an HMAC-SHA256 hash that only Stripe can generate using the shared `whsec_...` secret. `Webhook.constructEvent()` verifies this hash.

---

### Configuration Required

Add to `application-local.properties`:
```properties
stripe.webhook.secret=whsec_your_webhook_signing_secret_here
```

For local development, use the Stripe CLI to forward webhooks:
```bash
stripe listen --forward-to localhost:8080/api/payment/webhook
```

---

## 6. Production-Readiness: What's Implemented & What's Missing

### ✅ Implemented

| Feature | Details |
| :--- | :--- |
| Create PaymentIntent | Returns `clientSecret` for frontend Stripe.js to confirm |
| Server-side direct charge (`/pay`) | Charges saved card immediately |
| Input validation (null / type checks) | Prevents `NullPointerException` and `NumberFormatException` |
| Stripe signature verification (`/webhook`) | Guards against spoofed webhook calls |
| Async Refund on cancellation | `OrderCancelledListener` triggers `StripeService.refundPayment()` |
| PaymentStatus lifecycle | `PENDING → PAID → FAILED → REFUND_PENDING → REFUNDED / REFUND_FAILED` |
| Standalone `PaymentTransaction` entity | Dedicated table for multiple payment attempts per order, full audit trail |
| Stripe Customer ID in DB | `stripe_customer_id` on `users` table — backend auto-creates/looks up |
| `/webhook` excluded from JWT filter | Added to `SecurityConfig.permitAll()`, secured by Stripe signature instead |
| Idempotency guard on webhooks | Duplicate `succeeded` / `failed` events are safely skipped |
| Webhook failure handling | `payment_intent.payment_failed` updates Order & PaymentTransaction to FAILED |
| Refund transaction updates | `OrderCancelledListener` updates `PaymentTransaction` status + saves `stripe_refund_id` |
| Idempotency keys on outbound calls | `RequestOptions` with idempotency key on `PaymentIntent.create()` and `Refund.create()` |

---

### 🟡 Remaining Improvements

1. **Handling `requires_action` (3D Secure / OTP)**:
   - In `/pay`, setting `setConfirm(true)` works for simple cards, but European (SCA) or Indian (RBI) cards require 3D Secure/OTP authentication. 
   - **Fix:** When Stripe responds with `requires_action`, the backend must return the `client_secret` to the frontend, which will display the authentication modal instead of immediately succeeding or failing.

---

### ✅ Previously Pending — Now Completed

| # | Feature | Status |
| :--- | :--- | :--- |
| 1 | Standalone `PaymentTransaction` Entity | ✅ Done |
| 2 | Stripe Customer ID Mapping in DB | ✅ Done |
| 3 | `/webhook` excluded from JWT filter | ✅ Done |
| 4 | Idempotency Guard in Webhook Handler | ✅ Done |
| 5 | Webhook Failure Handling (`payment_failed`) | ✅ Done |
| 6 | Refund Transaction Updates | ✅ Done |
| 7 | Handling `requires_action` (3D Secure) | 🟡 Pending |
| 8 | Idempotency Keys on Outbound Calls | ✅ Done |
