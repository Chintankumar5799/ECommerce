# Practical Database Scenarios: 5 Million Rows, Indexing, and Connection Loss

This document contains the step-by-step walkthrough to practice production-level database problems locally using your Spring Boot application.

## Scenario 1: The 5 Million Row Challenge
We have created a Flyway migration (`V1__seed_5_million_orders.sql`) that uses PostgreSQL's native `generate_series()` function to efficiently insert **5,000,000 orders** into your database. 

### How to trigger it:
1. Start your Spring Boot application.
2. Flyway will automatically detect the new `V1` script and run it. 
3. *Note: It might take 10-30 seconds for the application to start as it writes 5 million records to your hard drive.*

> [!TIP]
> **Verification:** Open pgAdmin or DBeaver and run `SELECT count(*) FROM orders;`. You should see exactly 5,000,000.

---

## Scenario 2: Slow Query Optimization
We created a "Bad Query" in your `OrderRepository.java` that searches for orders by a specific address substring:
```java
@Query("SELECT o FROM Order o WHERE o.address LIKE %:keyword% ORDER BY o.totalAmount DESC")
List<Order> findSlowReportByAddress(@Param("keyword") String keyword, Pageable pageable);
```

### The Problem
Because `address` is not indexed, PostgreSQL is forced to do a **Sequential Scan** (checking every single one of the 5 million rows individually). 

### How to test the problem:
1. Open Postman or your browser.
2. Make a GET request to: `http://localhost:8081/api/order/v1/slow-report?keyword=Random`
3. Notice how it takes **5 to 10 seconds** to return the data. This is unacceptable in production!

### The Solution: Create an Index
To instantly solve this, we need to add an index to the database. Since we are doing a `LIKE %keyword%` search, a standard B-Tree index won't work well. We need a `pg_trgm` (Trigram) index or just a B-Tree if we drop the leading `%`. For practice, let's create a standard B-Tree index on `user_id` and `total_amount` or just `address`.

**Your Task to Solve It:**
Create a new Flyway migration file `src/main/resources/db/migration/V2__add_index_to_orders.sql` and add this exact code:
```sql
-- Creating a B-Tree index for sorting optimization
CREATE INDEX idx_orders_total_amount ON orders(total_amount DESC);

-- Creating a GiST/GIN index for fast text searching (Requires pg_trgm extension)
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX idx_orders_address_trgm ON orders USING gin (address gin_trgm_ops);
```
Once you restart the app and the migration runs, hit the API endpoint again. It will drop from 8 seconds to **under 50 milliseconds**.

---

## Scenario 3: Database Connection Loss & Resilience
What happens if your database crashes or the network drops while a user is making an API request? Usually, Spring Boot immediately throws an ugly `DataAccessResourceFailureException` and returns a 500 server error.

We have configured **Resilience4j** to handle this gracefully using the `@Retry` pattern.

### How we configured it:
1. In `application-local.properties`, we told HikariCP to fail fast if the DB doesn't respond in 2 seconds (`spring.datasource.hikari.connection-timeout=2000`).
2. We configured `resilience4j.retry.instances.dbRetry` to try up to 3 times, waiting 2 seconds between attempts.
3. We added `@Retry` to your `OrderController.java`.

### How to test the connection loss:
1. Hit the slow query endpoint: `http://localhost:8081/api/order/v1/slow-report?keyword=Random`
2. **Immediately stop your PostgreSQL instance** (e.g., stop the Docker container, or go to Windows Services and stop PostgreSQL).
3. Watch the Spring Boot logs! You will see Resilience4j catch the database error, wait 2 seconds, and retry.
4. After 3 failed attempts, it will trigger the `slowReportFallback` method.
5. In Postman, instead of a crashed server, you will receive a clean `503 Service Unavailable` response: 
> *"The database is currently struggling or disconnected. Please try again later. (Resilience4j Fallback Activated)"*



## Scenario 4: The N+1 Query Problem (Hibernate's Silent Killer)
This is the most common performance issue in Spring Boot applications using Hibernate.

The Problem
If you fetch a list of Orders and each Order has a list of OrderItems (a @OneToMany relationship), Hibernate will by default execute:

One query to fetch the list of 10 Orders.
N queries (10 more queries) to fetch the items for each of those orders!
If you load 1,000 orders, your application makes 1,001 database calls instead of 1. This causes massive network latency and CPU spikes.

How to test it:
Ensure your application-local.properties has spring.jpa.show-sql=true.
Hit the /api/order/v1/orderHistory endpoint.
Look at your console. You will see Hibernate rapidly firing SELECT * FROM order_items WHERE order_id = ? over and over again!
The Solution
Use a JOIN FETCH or an @EntityGraph to tell Hibernate to grab everything in a single SQL query. Your Task to Solve It: Change the query in OrderRepository.java to use a JOIN FETCH:

java

@Query("SELECT o FROM Order o JOIN FETCH o.orderItems WHERE o.user.id = :userId")
Page<Order> findByUserIdWithItems(@Param("userId") Long userId, Pageable pageable);



## Scenario 5: The "Offset Pagination" Nightmare (Deep Paging)
When you have 5 million rows, using page=1000000 & size=10 is incredibly dangerous.

The Problem
When you use PageRequest.of(page, size), Spring Boot generates SQL like: SELECT * FROM orders OFFSET 1000000 LIMIT 10; PostgreSQL cannot jump instantly to row 1,000,000. It has to fetch the first 1,000,000 rows, discard them, and return the next 10. This is called "Deep Paging" and it will crash your database CPU.

The Solution: Keyset Pagination (Cursor Pagination)
Instead of skipping rows by number (Offset), you skip rows by remembering the last ID you saw. Your Task to Solve It: Change your controller to accept a lastOrderId instead of a page number, and update your repository:

java

@Query("SELECT o FROM Order o WHERE o.id > :lastOrderId ORDER BY o.id ASC LIMIT 10")
List<Order> findNextPage(@Param("lastOrderId") Long lastOrderId);
This query uses the primary key index to jump instantly to the exact row in O(log N) time, completely bypassing the offset penalty!


##  Scenario 6: Handling Concurrency (Optimistic Locking)
What happens if two people try to buy the last item in stock at the exact same millisecond?

The Problem
User A hits checkout. The system reads the DB: stock = 1.
User B hits checkout at the same millisecond. The system reads the DB: stock = 1.
The system subtracts 1 for User A and updates the DB: stock = 0.
The system subtracts 1 for User B and updates the DB: stock = -1. You just sold an item you don't have, leading to a canceled order and an angry customer!
The Solution: Optimistic Locking
We solved this by adding an @Version field to Product.java. Whenever Hibernate reads a product, it remembers the version number (e.g., version = 1). When it tries to save the product, the SQL looks like this: UPDATE product SET stock = 0, version = 2 WHERE id = 5 AND version = 1;

How it protects you: If User A and User B both read version = 1, User A will successfully update it to version = 2. When User B tries to update it, they will say WHERE version = 1, but the database version is already 2. The database will affect 0 rows, and Hibernate will immediately throw an OptimisticLockException! You can catch this exception and tell User B: "Sorry, this item just went out of stock!"


## Scenario  7: Connection Pool Sizing (HikariCP)
You might have noticed we set maximum-pool-size=10 in application-local.properties. Why not 10,000?

The Problem
Opening a database connection takes a lot of memory and time. If you have 1,000 users hitting your site simultaneously, and your pool size is 1,000, PostgreSQL will try to context-switch between 1,000 threads simultaneously. It will freeze up entirely and nobody will get their data.

The Solution
The standard formula for connection pool sizing is: Connections = ((Core Count * 2) + Effective Spindle Count). If your database server has 4 CPU cores, the optimal pool size is usually around 10. It is mathematically proven that 10 connections processing queries sequentially is faster than 100 connections trying to process queries concurrently!


## Scenario 8: Database Overload & Read Replicas
As your E-Commerce site grows, 90% of your traffic will just be people browsing the homepage or searching for products (Reads). Only 10% will be people adding to cart or checking out (Writes).

The Problem
If you launch a huge marketing campaign, 50,000 people might hit your homepage. Your database CPU hits 100% just doing SELECT queries, and people trying to process payments (which need CPU to write to the DB) get connection timeouts.

The Solution
Read Replicas: You set up a secondary "Read-Only" copy of your database in AWS.
Spring Boot Routing: You configure Spring Boot so that any service method annotated with @Transactional(readOnly = true) automatically sends its SQL to the Read Replica!
Redis Caching: You add @Cacheable("homepage_products") to your product service. When the first user hits the homepage, the DB loads the products and saves them in Redis (RAM). The next 49,999 users get the products instantly from Redis without the database ever doing a single unit of work!

## Scenario 9: Atomic Queries vs Normal Queries (Race Conditions)
What happens if someone double-clicks the "Add to Cart" button so fast that two requests hit your server at the exact same millisecond?

The Problem (Normal Query)
In your CartService.java around line 42, you have a Normal Query pattern (Read-Modify-Write):

java

// 1. You read from the database
cart = existingProduct.get();
// 2. You modify the data in Java
cart.setQuantity(cart.getQuantity() + quantity);
// 3. You write to the database
cartRepository.save(cart);
The Race Condition: If the cart has 2 items, and Thread A and Thread B both read 2 at the same time. Thread A calculates 2 + 1 = 3. Thread B calculates 2 + 1 = 3. Both save 3 to the database. The user clicked it twice, but they only got 1 extra item instead of 2!

The Solution: Atomic Queries
An Atomic Query shifts the calculation away from Java and directly into the Database, utilizing the database's internal row locks.

Your Task to Solve It: Instead of reading, adding in Java, and saving, you write a direct @Modifying query in your CartRepository.java:

java

@Modifying
@Query("UPDATE Cart c SET c.quantity = c.quantity + :quantity WHERE c.user.id = :userId AND c.variant.variantId = :variantId")
int incrementCartQuantity(@Param("userId") Long userId, @Param("variantId") Long variantId, @Param("quantity") int quantity);
Because the database handles c.quantity = c.quantity + :quantity directly, it guarantees 100% mathematical accuracy, even if 10 threads hit it at the exact same millisecond!

