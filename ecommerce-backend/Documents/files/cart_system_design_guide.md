# Cart Module: Exhaustive Code Walkthrough & System Design Guide

This guide provides an exhaustive, method-by-method analysis of the entire Cart management infrastructure in the E-Commerce backend. For every single class and method, we document:
1. **Why it is needed** (Core purpose & architectural role)
2. **What happens if it is not present** (Errors, security risks, system failures)
3. **What do we write inside it** (Step-by-step logic and code flow)

---

## Table of Contents
1. [com.ecommerce.demo.cart.controller.CartController](#cartcontroller)
2. [com.ecommerce.demo.cart.service.CartService](#cartservice)
3. [com.ecommerce.demo.cart.repository.CartRepository](#cartrepository)

---

## 1. CartController.java

Exposes REST APIs under the base path `/api/cart` to allow authenticated users to add items to their shopping carts or wishlists, modify item status, retrieve cart summaries, and remove items.

### 1.1 Constructor
* **Signature:**
  ```java
  public CartController(CartService cartService)
  ```
* **Why is it needed?**
  Injects the `CartService` dependency using constructor injection, enabling the controller to delegate business logic operations (like adding items, listing, and deletions) to the service layer.
* **What happens if it is not present?**
  Spring cannot construct the controller bean at startup, or the `cartService` reference remains `null`, causing `NullPointerException`s when endpoint methods are called.
* **What do we write inside it?**
  Standard dependency assignment:
  ```java
  this.cartService = cartService;
  ```

### 1.2 `addToCart`
* **Signature:**
  ```java
  @PostMapping("/v1/addToCart")
  public ResponseEntity<CartResponse> addToCart(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestParam Long variantId,
          @RequestParam int quantity)
  ```
* **Why is it needed?**
  Exposes the HTTP endpoint `POST /api/cart/v1/addToCart` allowing users to add a specific quantity of a product variant to their shopping cart. It uses `@AuthenticationPrincipal` to securely extract the logged-in user's identity context without relying on client-supplied user IDs.
* **What happens if it is not present?**
  Buyers cannot add items to their cart, disabling the core e-commerce buying pipeline.
* **What do we write inside it?**
  1. Retrieve the authenticated user's ID: `Long userId = principal.getUserId();`.
  2. Call the service layer: `CartResponse cartResponse = cartService.addToCart(userId, variantId, quantity);`.
  3. Return HTTP `202 Accepted` status with the cart response details.

### 1.3 `addToWishlist`
* **Signature:**
  ```java
  @PostMapping("/v1/wishlist")
  public ResponseEntity<CartResponse> addToWishlist(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestParam Long variantId,
          @RequestParam int quantity)
  ```
* **Why is it needed?**
  Exposes `POST /api/cart/v1/wishlist` allowing users to add product variants to their personal wishlist for future purchasing consideration.
* **What happens if it is not present?**
  Wishlist saving is unsupported, limiting the platform's user engagement features.
* **What do we write inside it?**
  1. Extract the user's database primary key from the principal: `Long userId = principal.getUserId();`.
  2. Call the service layer wishlist method: `CartResponse cartResponse = cartService.addToWishlist(userId, variantId, quantity);`.
  3. Return the response inside `ResponseEntity.status(HttpStatus.ACCEPTED)`.

### 1.4 `changeStatus`
* **Signature:**
  ```java
  @PutMapping("/v1/changeStatus")
  public ResponseEntity<CartResponse> changeStatus(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestParam Long variantId)
  ```
* **Why is it needed?**
  Exposes `PUT /api/cart/v1/changeStatus` which acts as a toggle. It moves a specific item from the shopping cart into the wishlist, or vice versa, based on its current status.
* **What happens if it is not present?**
  Users must manually delete the item from the cart and search/add it to the wishlist (or vice versa), which results in a poor user experience.
* **What do we write inside it?**
  1. Extract the active user's ID.
  2. Call `cartService.changeStatus(userId, variantId)`.
  3. Return HTTP `202 Accepted` with the updated item details.

### 1.5 `getCartDetails`
* **Signature:**
  ```java
  @GetMapping("/v1/getCart")
  public ResponseEntity<Page<CartResponse>> getCartDetails(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestParam int page, @RequestParam int size)
  ```
* **Why is it needed?**
  Exposes `GET /api/cart/v1/getCart` to fetch the logged-in user's cart and wishlist items. It supports server-side pagination (`page` and `size`) to keep memory footprint and database query times low for large user carts.
* **What happens if it is not present?**
  Users cannot view the items they have accumulated, blocking cart review and checkout flows.
* **What do we write inside it?**
  1. Resolve `userId` from the authentication principal.
  2. Query paginated cart details: `Page<CartResponse> cartResponse = cartService.getCartDetails(userId, page, size);`.
  3. Return the paginated response inside HTTP `202 Accepted`.

### 1.6 `removeFromCart`
* **Signature:**
  ```java
  @DeleteMapping("/v1/remove")
  public ResponseEntity<String> removeFromCart(@AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestParam Long variantId)
  ```
* **Why is it needed?**
  Exposes `DELETE /api/cart/v1/remove` to delete a specific product variant from the user's cart or wishlist database records.
* **What happens if it is not present?**
  Items can never be removed once added to the cart, forcing users to buy everything or abandon their account.
* **What do we write inside it?**
  1. Extract `userId` from the principal.
  2. Execute the deletion: `cartService.removeItem(userId, variantId);`.
  3. Return HTTP `202 Accepted` with success text `"Item remove Successfully"`.

---

## 2. CartService.java

Provides the transaction-wrapped business logic for cart manipulations.

### 2.1 Constructor
* **Signature:**
  ```java
  public CartService(CartRepository cartRepository)
  ```
* **Why is it needed?**
  Injects the JpaRepository interface `CartRepository` to execute database queries.
* **What happens if it is not present?**
  The service layer cannot perform database CRUD operations, causing compilation or startup errors.
* **What do we write inside it?**
  Initialize the repository field: `this.cartRepository = cartRepository;`.

### 2.2 `addToCart`
* **Signature:**
  ```java
  @Transactional
  public CartResponse addToCart(Long userId, Long variantId, int quantity)
  ```
* **Why is it needed?**
  Implements the logic to add product variants to the cart. It checks if the item is already present. If yes and the status is already `CART`, it performs an **atomic database increment** to avoid concurrency race conditions. If it was previously in `WISHLIST`, it updates the status. Otherwise, it inserts a brand new cart record.
* **What happens if it is not present?**
  The application cannot process adds, handle quantity increments, or transition wishlist items to the active cart.
* **What do we write inside it?**
  1. Check if the user already has this variant in their cart/wishlist table: `Optional<Cart> existingProduct = cartRepository.findCartByUserIdAndVariantId(userId, variantId);`
  2. If the item is already present:
     - Check status: If `CartStatus.CART`, execute an atomic update query:
       `cartRepository.incrementCartQuantity(userId, variantId, quantity, CartStatus.CART);`
       Update the in-memory object: `cart.setQuantity(cart.getQuantity() + quantity);`
     - If status was `WISHLIST`, change status to `CartStatus.CART`, override quantity, and save:
       `cart.setStatus(CartStatus.CART); cart.setQuantity(quantity); cartRepository.save(cart);`
  3. If the item is not present:
     - Create a new `Cart` entity, assign a proxy `User` entity (with `userId` set) and `ProductVariants` entity (with `variantId` set) to avoid loading the full entity records.
     - Set quantity and set status to `CartStatus.CART`.
     - Persist using `cartRepository.save(cart)`.
  4. Map the resulting state to `CartResponse` and return it.

### 2.3 `addToWishlist`
* **Signature:**
  ```java
  public CartResponse addToWishlist(Long userId, Long variantId, int quantity)
  ```
* **Why is it needed?**
  Implements the backend logic for adding items to the wishlist.
* **What happens if it is not present?**
  Users cannot save items for later.
* **What do we write inside it?**
  1. Look up the existing record: `cartRepository.findCartByUserIdAndVariantId(userId, variantId);`.
  2. If present:
     - If currently marked as `WISHLIST`, increment the quantity.
     - If marked as `CART`, change the status to `WISHLIST` and override quantity.
  3. If not present:
     - Instantiate `Cart` entity.
     - Assign user reference, variant reference, quantity, and status `CartStatus.WISHLIST`.
  4. Save the entity, map to `CartResponse` and return.

### 2.4 `changeStatus`
* **Signature:**
  ```java
  public CartResponse changeStatus(Long userId, Long variantId)
  ```
* **Why is it needed?**
  Handles the database transaction to toggle an item between the cart and the wishlist.
* **What happens if it is not present?**
  The toggle capability cannot be executed, causing operations to fail.
* **What do we write inside it?**
  1. Retrieve the cart record: `cartRepository.findCartByUserIdAndVariantId(userId, variantId)`
  2. If missing, throw a `ResourceNotFoundException("No product found")`.
  3. Check the current status:
     - If `CartStatus.CART`, update to `CartStatus.WISHLIST`.
     - If `CartStatus.WISHLIST`, update to `CartStatus.CART`.
  4. Save the entity, map the updated state to `CartResponse` and return it.

### 2.5 `getCartDetails`
* **Signature:**
  ```java
  @Transactional(readOnly = true)
  public Page<CartResponse> getCartDetails(Long userId, int page, int size)
  ```
* **Why is it needed?**
  Queries the database for a user's items and maps them to clean DTOs containing calculated values (like product name, offer price, variant attributes) for display on the cart interface. It is marked as `readOnly = true` to optimize Hibernate dirty checking and session management.
* **What happens if it is not present?**
  The user cannot see what is inside their cart.
* **What do we write inside it?**
  1. Construct a pageable object: `Pageable pageable = PageRequest.of(page, size);`
  2. Retrieve the page of Cart entities: `Page<Cart> cartPage = cartRepository.findByUserId(userId, pageable);`
  3. Map the entities to `CartResponse` objects:
     - Copy basic fields: `id`, `quantity`, `status`, `userId`.
     - If the variant is loaded, resolve variant attributes: `variantId`, `price`, `offerPrice`, `variantAttributes`.
     - Resolve the parent product name: `variant.getProduct().getProductName()`.
  4. Return the mapped page list.

### 2.6 `removeItem`
* **Signature:**
  ```java
  @Transactional
  public String removeItem(Long userId, Long variantId)
  ```
* **Why is it needed?**
  Executes a delete transaction against the database to remove the item from the cart table.
* **What happens if it is not present?**
  Items cannot be deleted from the database.
* **What do we write inside it?**
  Call the repository delete method: `cartRepository.deleteByUserIdAndVariantVariantId(userId, variantId);` and return `"Item removed Successfully"`.

---

## 3. CartRepository.java

A repository interface extending `JpaRepository` to perform CRUD operations on the `Cart` database table.

### 3.1 `findCartByUserIdAndVariantId`
* **Signature:**
  ```java
  @Query("Select e from Cart e where e.user.id = :userId AND e.variant.variantId = :variantId")
  Optional<Cart> findCartByUserIdAndVariantId(@Param("userId") Long userId, @Param("variantId") Long variantId);
  ```
* **Why is it needed?**
  Locates a specific cart row for a given user and product variant.
* **What happens if it is not present?**
  We cannot check if an item is already present in the cart, leading to duplicate rows in the database.
* **What do we write inside it?**
  Expose a JPQL query that filters `Cart` entities where `e.user.id` matches the user parameter and `e.variant.variantId` matches the variant parameter.

### 3.2 `findByUserId`
* **Signature:**
  ```java
  Page<Cart> findByUserId(Long userId, Pageable pageable);
  ```
* **Why is it needed?**
  Retrieves a paginated list of all cart/wishlist items belonging to a specific user.
* **What happens if it is not present?**
  We cannot paginate user cart displays.
* **What do we write inside it?**
  Spring Data JPA automatically parses the method name to generate a paginated SQL query filtering by `user.id`.

### 3.3 `findAllByUserId`
* **Signature:**
  ```java
  List<Cart> findAllByUserId(Long userId);
  ```
* **Why is it needed?**
  Retrieves the full list of cart/wishlist items for a user in a single list. It is used during the checkout process to compile order items.
* **What happens if it is not present?**
  We cannot checkout all items from the cart.
* **What do we write inside it?**
  Spring Data JPA automatically maps this to a query selecting all rows matching `user.id`.

### 3.4 `deleteByUserIdAndVariantVariantId`
* **Signature:**
  ```java
  void deleteByUserIdAndVariantVariantId(Long userId, Long variantId);
  ```
* **Why is it needed?**
  Deletes the cart record matching a specific user ID and variant ID.
* **What happens if it is not present?**
  We cannot delete single items from the cart.
* **What do we write inside it?**
  Spring Data JPA generates a `DELETE` query filtering by user ID and variant ID.

### 3.5 `incrementCartQuantity`
* **Signature:**
  ```java
  @Modifying
  @Query("UPDATE Cart c SET c.quantity=c.quantity+:quantity WHERE c.user.id=:userId AND c.variant.variantId=:variantId AND c.status=:status")
  int incrementCartQuantity(@Param("userId") Long userId, @Param("variantId") Long variantId,
          @Param("quantity") int quantity, @Param("status") com.ecommerce.demo.cart.entity.CartStatus status);
  ```
* **Why is it needed?**
  **Crucial Concurrency Feature (Atomic Update):**
  If two requests try to increment the quantity of the same item at the same time, a standard read-modify-write pattern (`setQuantity(getQuantity() + X)`) can result in a **Lost Update** anomaly. 
  This query updates the database row directly using an atomic SQL statement (`SET quantity = quantity + :quantity`). This delegates locks to the database transaction engine, ensuring mathematical precision.
* **What happens if it is not present?**
  Concurrent additions of the same product variant to the cart will suffer from race conditions, resulting in incorrect quantity tallies.
* **What do we write inside it?**
  Annotate the method with `@Modifying` (declaring that this is a write query) and write a JPQL update query that increments the `quantity` column directly in the database where user ID, variant ID, and status match the parameters.
