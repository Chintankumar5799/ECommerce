# 🛍️ Category & Product Module — Deep Dive

This document explains the entire flow of the **Category**, **SubCategory**, and **Product** modules.
For every annotation, it explains **what it is**, **why we use it here**, and **how it flows internally**.

---

## 1. 📂 Category Flow

### `POST /api/category/v1/newCategory`

**Who uses it:** Only `SELLER` (and usually `ADMIN`). Secured via `@PreAuthorize("hasRole('SELLER')")`.

**Full Flow:**
1. Controller receives `categoryName` as a `@RequestParam`.
2. Calls `CategoryService.addCategory(categoryName)`.
3. Inside the service:
   - We check if this name already exists using `categoryRepository.findByCategoryNameIgnoreCase(categoryName)`.
   - If it exists → throw `RuntimeException("Category already exists")`.
   - If not → create new `Category` entity, set the name, and call `categoryRepository.save(category)`.
4. Controller wraps the response in `ResponseEntity.status(HttpStatus.CREATED)`.

**Why duplicate check at application level AND database level?**
- **Application level (`isPresent()` check):** Returns a clear, readable error message to the frontend like *"Category 'Electronics' already exists"* instead of a cryptic DB error.
- **Database level (`unique = true` on column):** Acts as a **safety net**. If two requests arrive at the *exact same millisecond* (race condition), the first one passes the application check, but the second one will get rejected at the DB level. Both layers are needed.

---

### `GET /api/category/v1/getCategory`

**Who uses it:** Anyone (Buyers, Sellers, Admins).

**Full Flow:**
1. Controller calls `categoryService.getAllCategory()`.
2. Spring checks the cache first. If data exists → returns immediately without hitting DB.
3. If cache is empty → calls `categoryRepository.findAllWithSubCategories()`.
4. Maps result to `CategoryResponse` and returns.

---

#### 🔶 Deep Dive: `@Cacheable("categories")`

**What it is:** A Spring annotation that tells Spring to cache the return value of a method.

**When is it used:** When a method is expensive (DB query, API call) and the data doesn't change frequently.

**Why we use it here:** The list of categories is read thousands of times per day (every product listing page, dropdown menu, etc.) but categories are rarely added. Without caching, every user request would hit the database just to get the same list again and again.

**How it flows internally:**
```
First request:
User calls /v1/getCategory
  → Spring checks cache ("categories") → MISS (empty)
  → Executes getAllCategory() → hits the DB
  → Stores result in cache with key "categories"
  → Returns data to user

All subsequent requests:
User calls /v1/getCategory
  → Spring checks cache ("categories") → HIT (found)
  → Returns cached result DIRECTLY, DB is never touched
  → Extremely fast response
```

**How it pairs with `@CacheEvict`:** When a new category is added, the cache becomes stale (it shows old data). So on the `addCategory` method, we would add `@CacheEvict(value = "categories", allEntries = true)` to clear the cache and force the next request to re-fetch fresh data from DB.

**What happens by default (without Redis):** Spring uses a simple in-memory `ConcurrentHashMap` as the cache. This means the cache is local to one server instance and is lost on restart.

---

#### 🔶 Deep Dive: `findAllWithSubCategories()` and N+1 Problem

**The Problem (N+1 Query):**
```
If we call categoryRepository.findAll():
  Query 1: SELECT * FROM category → returns 10 categories
  Query 2: SELECT * FROM sub_category WHERE category_id = 1
  Query 3: SELECT * FROM sub_category WHERE category_id = 2
  Query 4: SELECT * FROM sub_category WHERE category_id = 3
  ... and so on for all 10 categories = 11 total queries!
```
This is the **N+1 problem**: 1 query for the parent + N queries for each child. With 100 categories, it's 101 queries.

**The Solution (JOIN FETCH):**
```java
@Query("SELECT DISTINCT c FROM Category c LEFT JOIN FETCH c.subCategories")
List<Category> findAllWithSubCategories();
```
This generates a single SQL:
```sql
SELECT DISTINCT c.*, s.* FROM category c LEFT JOIN sub_category s ON s.category_id = c.id
```
One query returns everything. The `DISTINCT` prevents duplicate `Category` rows when one category has multiple subcategories.

---

## 2. 🗂️ SubCategory Flow

### `POST /api/subCategory/v1/newSubCategory`

**Who uses it:** `SELLER` / `ADMIN`.

**Full Flow:**
1. Controller receives `SubCategoryRequest` (contains `specificationName` and `categoryId`).
2. Calls `subCategoryService.addSubCategory(subCategoryRequest)`.
3. Inside the service:
   - Fetch the parent category: `categoryRepository.findById(categoryId).orElseThrow(...)`.
   - If category doesn't exist → throw `ResourceNotFoundException("Category not found")`.
   - Create new `SubCategory` entity, set `specificationName` and link the parent `category` object.
   - Save and return response.

**Why fetch the Category object before saving?**
- We need the actual `Category` **entity object** to set the relationship (`subCategory.setCategory(category)`).
- JPA needs a managed entity object, not just the ID, to create a proper foreign key link in the DB.
- This also validates that the `categoryId` the frontend sent actually exists.

---

## 3. 📦 Product Flow

### `POST /api/product/v1/newProduct`

**Who uses it:** `SELLER` only. Secured via `@PreAuthorize("hasRole('SELLER')")`.

**Full Flow:**
1. Controller consumes `multipart/form-data` (because we send JSON + image files in one request).
2. `requestStr` (a raw JSON string) is converted to `ProductRequest` using `objectMapper.readValue()`.
3. `jsonAttributes` (another raw JSON string) is converted to `JsonNode` using `objectMapper.readTree()`.
4. Calls `productService.addProduct(principal.getUserId(), request, jsonNode, images)`.
5. Inside the service:
   - Validates that `subCategoryId` is not null.
   - Fetches `SubCategory` and `User (Seller)` from DB.
   - Creates `Product` entity, sets all fields, links images.
   - Saves the product.
   - Iterates over variants, creates `ProductVariants` entities, and saves them.
   - Publishes `ProductVectorSyncEvent` for each variant (for AI search indexing).
6. Returns `ProductResponse`.

---

#### 🔶 Deep Dive: `readValue` vs `readTree`

| | `readValue()` | `readTree()` |
|:---|:---|:---|
| **Output type** | Strongly-typed Java class | Flexible `JsonNode` (tree) |
| **Use when** | You know the exact structure | Structure is dynamic/varies |
| **Example** | `ProductRequest` has known fields | `variantAttributes` can be `{color, size}` or `{RAM, Storage}` etc. |
| **Error on unknown field** | Yes (unless configured) | No, stores everything |

**In our code:** `productRequest` always has `productName`, `price`, etc. → `readValue`. But `jsonAttributes` changes per product category (shoes have size/color, phones have RAM/storage) → `readTree` into `JsonNode`.

---

#### 🔶 Deep Dive: `@CacheEvict(value = "products", allEntries = true)`

**What it is:** Tells Spring to **delete/clear** the named cache when this method is called.

**When is it used:** When you modify data that is currently cached, so the cache doesn't serve stale (old) data.

**Why we use it here:** `getAllProducts()` is marked with `@Cacheable("products")` — meaning the product list is stored in cache. When we add a new product via `addProduct()`, the cached list is now outdated (it's missing the new product). `@CacheEvict` ensures that cache is cleared, so the next call to `getAllProducts()` will re-fetch from the DB.

**How it flows:**
```
Seller adds new Product:
  → addProduct() is called
  → @CacheEvict triggers → "products" cache is cleared
  → Product is saved to DB

Next user calls /v1/allProducts:
  → @Cacheable checks cache → MISS (it was evicted)
  → Fetches fresh list from DB (includes the new product)
  → Stores in cache again
```

**`allEntries = true` explained:** Removes ALL entries in the "products" cache bucket. The alternative is `key = "#id"` to only remove a specific cached item by its key. Since our cache holds the full product list (not individual products), we must clear all.

---

### `GET /api/product/v1/allProducts`

**Full Flow:**
1. Controller calls `productService.getAllProducts()`.
2. `@Cacheable("products")` checks if result is in cache → if yes, returns immediately.
3. If not, `productRepository.findAll()` fetches everything from DB.
4. *(Improvement)* If list is null or empty → throw `404 NOT_FOUND`.
5. Maps each `Product` to `ProductResponse` and returns.

---

### `GET /api/product/v1/getProductBySubCategory`

**Full Flow:**
1. Controller receives `subCategoryId`, `page` (default 0), `size` (default 10).
2. Calls `productService.getProductBySubCategory(subCategoryId, page, size)`.
3. Inside service:
   - `PageRequest.of(page, size)` creates a `Pageable` object (tells DB "give me page 0 with 10 items").
   - `productRepository.findBySubCategoryId(subCategoryId, pageable)` returns a `Page<Product>`.
   - Spring Data JPA auto-generates: `SELECT * FROM product WHERE sub_category_id = ? LIMIT 10 OFFSET 0`.
4. Uses `productPage.map(...)` to convert each `Product` → `ProductResponse`.
5. Returns `Page<ProductResponse>` (includes metadata: total pages, total items, current page).

**Why `Page<ProductResponse>` instead of `List<>`?** Because `Page` carries extra info: how many total products exist, how many pages there are, what the current page is. The frontend needs this to show "Page 3 of 12".

---

### `GET /api/product/v1/getProductVariant`

**Full Flow:**
1. Controller receives `productId`.
2. `productVariantsRepository.findByProductId(productId)` fetches all variants for that product.
3. For each variant:
   - Sets price, offerPrice, discount, variantId.
   - Converts `variantAttributes` (JsonNode) → plain Java Object.
4. Returns `List<ProductResponse>`.

**Why is there a JSON conversion step?**
`variantAttributes` is stored as `jsonb` in Postgres. When Java reads it, Hibernate loads it as a `JsonNode` object. If you return `JsonNode` directly in your API response, Jackson serializes the internal node metadata instead of the actual JSON values, giving you messy output. The fix is to round-trip it through a string: `JsonNode → toString() → readValue() → plain Object`.

---

### `POST /api/product/v1/buyProduct`

**Full Flow:**
1. Controller receives `variantId` and `quantity`.
2. Calls `productService.buyProduct(variantId, quantity)`.
3. Inside the service (wrapped in `@Transactional`):
   - `findByIdForUpdate(variantId)` — fetches the variant with a **row-level lock**.
   - Checks `variant.getQuantity() >= quantity` — throws 400 if insufficient stock.
   - Sets `variant.setQuantity(old - requested)` — decrements stock.
   - Builds and returns `PurchaseResponse`.

---

#### 🔶 Deep Dive: `findByIdForUpdate` — Pessimistic Locking

**What is it?** A repository query annotated with `@Lock(LockModeType.PESSIMISTIC_WRITE)`. Generates SQL:
```sql
SELECT * FROM product_variants WHERE variant_id = ? FOR UPDATE
```
The `FOR UPDATE` tells the database to **lock that specific row** until the current transaction commits or rolls back.

**Why do we need it?** Imagine two users try to buy the last item simultaneously:
```
Without lock:                         | With FOR UPDATE lock:
-------------------------------------|--------------------------------------
User A reads: quantity = 1           | User A reads + LOCKS the row: qty = 1
User B reads: quantity = 1           | User B tries to read → BLOCKED (waiting)
User A buys: sets quantity = 0 → OK  | User A buys: sets qty = 0 → commits
User B buys: sets quantity = 0 → OK  | Lock released → User B reads qty = 0
BOTH succeed! Item oversold!          | User B → sees 0 → throws "Insufficient stock"
```
Without the lock, both users get the item even though there's only one in stock. With the lock, only one can proceed at a time.

---

#### 🔶 Deep Dive: `@Retryable`

**What it is:** A Spring annotation that **automatically retries a method** if it throws a specific exception.

**When is it used:** When failures are transient (temporary) — like a database lock timeout or a brief network hiccup. These failures would succeed if you simply tried again.

**Why we use it here:**
```java
@Retryable(
  retryFor = { CannotAcquireLockException.class },
  maxAttempts = 3,
  backoff = @Backoff(delay = 500)
)
```
Under very high traffic, the DB lock from `findByIdForUpdate` can time out or deadlock (two transactions waiting for each other). Instead of immediately failing with a 500 error, Spring will:
- Wait 500ms
- Try the entire method again
- Up to 3 times before finally giving up

**How it flows:**
```
Attempt 1 → DB deadlock → CannotAcquireLockException
Spring waits 500ms...
Attempt 2 → DB deadlock → CannotAcquireLockException
Spring waits 500ms...
Attempt 3 → DB lock available → SUCCESS ✅
```
**When NOT to use it:** Don't retry on `400 BAD_REQUEST` type errors (user sent wrong data — retrying won't fix it). Only retry on infrastructure/timing issues.

---

#### 🔶 Deep Dive: `Optional` vs `orElseThrow` — When to use which?

| Situation | Use |
|:---|:---|
| Data **must** exist (buying a product, fetching an order) | `.orElseThrow(() -> new Exception(...))` |
| Data **might not** exist and absence is valid | `Optional.isPresent()` + handle both cases |
| Checking if something exists before creating | `findBy...().isPresent()` → throw if true |

**Example in this module:**
- `findByCategoryNameIgnoreCase()` → use `isPresent()` because "not found" is the *happy path* (means we can create it).
- `findById(productId).orElseThrow()` → use `orElseThrow()` because product *must* exist to buy it. If not found → it's an error.

---

### `POST /api/product/v1/filter`

**Full Flow:**
1. Controller receives: `categoryId`, `subCategoryId`, `minPrice`, `maxPrice`, `page`, `size`, `sortBy`, `direction`.
2. Calls `productService.filterProducts(...)`.
3. Inside service, uses JPA **`Specification`** to build a dynamic WHERE clause:
   - Starts with `spec = (root, query, cb) -> null` (an empty spec = no filter).
   - If `categoryId != null` → appends `AND sub_category.category_id = ?`.
   - If `subCategoryId != null` → appends `AND sub_category_id = ?`.
   - If `minPrice != null` → appends `AND offer_price >= ?`.
   - If `maxPrice != null` → appends `AND offer_price <= ?`.
4. Creates `Pageable` with sort: `PageRequest.of(page, size, Sort.by(direction, sortBy))`.
5. Calls `productRepository.findAll(spec, pageable)` — Spring generates the full query dynamically.
6. Maps to `ProductResponse` and returns `Page`.

**Why `Specification` instead of multiple repository methods?**
Without Specification, you'd need a separate repository method for every combination:
```
findByCategoryId(...)
findByCategoryIdAndMinPrice(...)
findByCategoryIdAndSubCategoryIdAndMinPriceAndMaxPrice(...)
...
```
With 4 filters, that's 2⁴ = 16 possible combinations! `Specification` lets you compose them dynamically with 0 extra repository methods.

---

### `DELETE /api/product/v1/removeProduct`

**Current Flow:**
1. Controller receives `productId`.
2. Calls `productService.removeProducts(productId)`.
3. `productRepository.deleteById(productId)` — hard deletes the row.
4. Returns "Product is removed".

**⚠️ Current Problem — No Principal Check:**
Currently, any logged-in user can delete any product by passing its ID. User 5 can delete a product created by User 10. This is a critical security gap.

**Suggested Fix:**
1. Add `@AuthenticationPrincipal CustomUserPrincipal principal` to the controller method.
2. In service, fetch the product and check if `product.getSeller().getId().equals(principal.getUserId())`.
3. If they don't match AND user is not `ADMIN` → throw `403 FORBIDDEN`.

---

## 🚀 Production Readiness

### ✅ Applied (Done)
1. **Duplicate Category Prevention:** Added `unique = true` on `Category.categoryName` column + application-level `isPresent()` check.
2. **Soft Deletes on Product:** Both `Product` and `ProductVariants` now use `@SQLDelete` and `@SQLRestriction("deleted=false")`. Calling `deleteById` safely performs a soft delete instead of erasing historical order data.

3. **Batch Variant Save:** Replaced individual `.save()` calls in a loop with `saveAll(list)` for all variants at once in `addProduct`.
4. **JSON Helper Method:** Extracted repeated `JsonNode → Object` conversion into a shared `convertJsonNodeToObject()` helper in `ProductService`.
5. **Null Check in `getAllProducts`:** Added `404 NOT_FOUND` check when the product list is empty instead of returning an empty list silently.
6. **Secure `removeProduct`:** Added Principal ownership check so only the product's Seller or an Admin can delete it.
7. **Optimistic Locking on ProductVariants:** Replaced the Pessimistic Lock (`FOR UPDATE`) with Spring Data JPA's `@Version` optimistic locking. This is non-blocking and highly scalable for traffic spikes.
8. **Smarter Cache Eviction:** Implemented `StringRedisTemplate` wildcard deletion (`productsBySubCategory::categoryId-*`) instead of wiping out the entire product cache bucket. Redis safely handles pagination DTOs using a custom `RestPageImpl`.

🎉 **The Category Module is now 100% Production Ready!**
