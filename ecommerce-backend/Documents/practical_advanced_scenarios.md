# Practical Scenarios: Logback, Concurrency, and Apache Kafka (Discussion Mode)

This document contains 6 advanced, production-level engineering problems/scenarios for Logging (Logback), Concurrency, and Message Streaming (Kafka). We will discuss and implement the solutions one by one.

---

## Part 1: Observability & Logging (Logback)

### Scenario 1: Distributed Tracing & MDC (Mapped Diagnostic Context)
**The Problem:**
In a production system processing thousands of requests, standard logs look like a jumbled mess of statements from different threads. When a user experiences an error (like a `500 Internal Server Error`), it is extremely difficult to search the logs and trace the exact sequence of actions that led to that specific failure for that specific request.

---

### Scenario 2: Logback Rolling Files & Structured JSON Logging
**The Problem:**
Writing text logs directly to a single server file causes it to grow indefinitely, which will eventually eat up 100% of the server's disk space and crash the system. Additionally, machines and log analysis tools (like ELK Stack or Datadog) struggle to query and index raw, multi-line text logs.

---

## Part 2: Concurrency & Async Processing

### Scenario 3: Asynchronous Non-Blocking Tasks
**The Problem:**
During checkout, the system must process the payment, update stock, send a Slack notification to the seller, and send an email invoice to the customer. When done synchronously inside the main web request thread, the checkout API takes a long time to respond, and if the email server or Slack API experiences latency or downtime, the customer's checkout fails or times out.

---

### Scenario 4: Concurrency & Flash Sales (Optimistic vs. Pessimistic Locking)
**The Problem:**
Optimistic locking (`@Version`) is lightweight and fast for low-concurrency updates. However, during a high-traffic flash sale where thousands of users check out the same limited stock item at the exact same millisecond, optimistic locking causes nearly 99% of requests to fail with transaction rollbacks. Users get card declines and errors even though stock was technically available.

---

## Part 3: Event-Driven Architecture (Apache Kafka)

### Scenario 5: Event Streaming & Message Ordering
**The Problem:**
We want to decouple our Order service from the Notification and Inventory services. When an order is completed, we want to publish a message. However, network retries by the publisher can write duplicate messages or write them out of order (e.g., an `OrderCancelledEvent` arriving before an `OrderCreatedEvent`), which corrupts the downstream databases.

---

### Scenario 6: Head-of-Line Blocking & Resilient Consumption (DLQ)
**The Problem:**
Your Notification service consumes order events from Kafka to send verification emails. If the external email service goes down temporarily, processing the current email message fails. If the consumer simply blocks and retries the failed message indefinitely, it creates "Head-of-Line Blocking"—preventing all other successful order notifications from being processed, causing a massive lag.
