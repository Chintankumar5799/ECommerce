# Product & Category Module: Exhaustive Code Walkthrough & System Design Guide

This guide provides an exhaustive, method-by-method analysis of the Product and Category catalog infrastructure in the E-Commerce backend. For every single class and method, we document:
1. **Why it is needed** (Core purpose & architectural role)
2. **What happens if it is not present** (Errors, security risks, system failures)
3. **What do we write inside it** (Step-by-step logic and code flow)

---

## Table of Contents
1. [com.ecommerce.demo.category.controller.CategoryController](#categorycontroller)
2. [com.ecommerce.demo.category.service.CategoryService](#categoryservice)
3. [com.ecommerce.demo.category.repository.CategoryRepository](#categoryrepository)
4. [com.ecommerce.demo.category.controller.ProductController](#productcontroller)
5. [com.ecommerce.demo.category.service.ProductService](#productservice)
6. [com.ecommerce.demo.category.repository.ProductVariantsRepository](#productvariantsrepository)
7. [com.ecommerce.demo.category.controller.SubCategoryController](#subcategorycontroller)
8. [com.ecommerce.demo.category.service.SubCategoryService](#subcategoryservice)

---

## 1. CategoryController.java

Exposes endpoints under `/api/category` for managing high-level catalog categories.

### 1.1 Constructor
* **Signature:**
  ```java
  public CategoryController(CategoryService categoryService)
  ```
* **Why is it needed?**
  Injects the `CategoryService` dependency.
* **What happens if it is not present?**
  The controller fails to boot or throws `NullPointerException`s when endpoint methods are accessed.
* **What do we write inside it?**
  Assigns the service dependency to a private field.

### 1.2 `getHi`
* **Signature:**
  ```java
  @GetMapping("/getHi")
  public String getHi()
  ```
* **Why is it needed?**
  Acts as a basic sanity check/smoke test endpoint to verify the category routing is functional.
* **What happens if it is not present?**
  We lose a quick verify method for testing base endpoints without auth.
* **What do we write inside it?**
  `return "Hello";`.

### 1.3 `addCategory`
* **Signature:**
  ```java
  @PreAuthorize("hasRole('SELLER')")
  @PostMapping("/v1/newCategory")
  public ResponseEntity<CategoryResponse> addCategory(@RequestParam String categoryName)
  ```
* **Why is it needed?**
  Exposes `POST /api/category/v1/newCategory` restricting write operations to roles of type `'SELLER'` (or Admin) to create new main categories in the e-commerce store catalog.
* **What happens if it is not present?**
  No new categories can be added to the database.
* **What do we write inside it?**
  1. Call `categoryService.addCategory(categoryName);`.
  2. Return HTTP `201 Created` with the response body.

### 1.4 `getAllCategory`
* **Signature:**
  ```java
  @GetMapping("/v1/getCategory")
  public ResponseEntity<List<CategoryResponse>> getAllCategory()
  ```
* **Why is it needed?**
  Exposes `GET /api/category/v1/getCategory` enabling public clients to pull down the entire store directory structure (categories and their child subcategories) to build the shop navigation bar.
* **What happens if it is not present?**
  Store catalog directories cannot be fetched, making it impossible for buyers to browse catalog hierarchies.
* **What do we write inside it?**
  1. Fetch category list: `categoryService.getAllCategory();`.
  2. Return inside HTTP `202 Accepted` body.

---

## 2. CategoryService.java

Business service class containing logical wrappers for category manipulation.

### 2.1 Constructor
* **Signature:**
  ```java
  public CategoryService(CategoryRepository categoryRepository, SubCategoryRepository subCategoryRepository, CategoryMapper categoryMapper)
  ```
* **Why is it needed?**
  Injects database repositories for `Category` and `SubCategory` entities and the MapStruct `CategoryMapper` class.
* **What happens if it is not present?**
  The class fails compilation or cannot perform database/DTO conversions.
* **What do we write inside it?**
  Standard constructor field mappings.

### 2.2 `addCategory`
* **Signature:**
  ```java
  public CategoryResponse addCategory(String categoryName)
  ```
* **Why is it needed?**
  Saves a new Category record to the database.
* **What happens if it is not present?**
  We cannot create new categories.
* **What do we write inside it?**
  1. Instantiate a new `Category` entity.
  2. Set the `categoryName`.
  3. Call `categoryRepository.save(category)`.
  4. Map the ID and name to `CategoryResponse` and return it.

### 2.3 `getAllCategory`
* **Signature:**
  ```java
  @Cacheable("categories")
  public List<CategoryResponse> getAllCategory()
  ```
* **Why is it needed?**
  Retrieves categories with their subcategories.
  - **Performance Feature 1: Caching**
    Catalog directories change rarely. `@Cacheable("categories")` intercept requests and serve responses directly from memory (Redis/Ehcache), bypassing the database entirely.
  - **Performance Feature 2: N+1 Prevention**
    Rather than letting Hibernate lazy-load subcategories for *every* category (which triggers 1 query for categories, plus $N$ additional queries to fetch subcategories for each category, known as the **N+1 query problem**), it uses a single join-fetch query.
* **What happens if it is not present?**
  Fetching directories will result in bad database performance due to excessive N+1 queries.
* **What do we write inside it?**
  1. Run query fetching categories and subcategories in one go: `List<Category> categoryList = categoryRepository.findAllWithSubCategories();`
  2. Map using the MapStruct component: `return categoryMapper.toCategoryResponseList(categoryList);`

### 2.4 `mapSubcategories`
* **Signature:**
  ```java
  public List<SubCategoryResponse> mapSubcategories(List<SubCategory> subCategoryList, String categoryName)
  ```
* **Why is it needed?**
  Acts as a helper mapping logic to map database `SubCategory` entity entities to response objects without database access (manipulating elements in memory).
* **What happens if it is not present?**
  We would have to write manual loop mappings repeatedly across different service layers.
* **What do we write inside it?**
  Iterate through `SubCategory` list, build `SubCategoryResponse`, set category name, id, specification name, subcategory name, and return the list.

### 2.5 `getAllSubcategory`
* **Signature:**
  ```java
  public List<SubCategoryResponse> getAllSubcategory(Long id)
  ```
* **Why is it needed?**
  Queries the database for subcategories belonging to a specific parent category ID.
* **What happens if it is not present?**
  Users cannot view subcategories belonging to a selected parent category.
* **What do we write inside it?**
  1. Retrieve subcategories from repository: `subCategoryRepository.findByCategoryId(id)`.
  2. Loop and map each item to a `SubCategoryResponse` containing the parent category name.
  3. Return the mapped list.

---

## 3. CategoryRepository.java

A repository wrapper containing custom queries for optimizations.

### 3.1 `findAllWithSubCategories`
* **Signature:**
  ```java
  @Query("SELECT DISTINCT c FROM Category c LEFT JOIN FETCH c.subCategories")
  List<Category> findAllWithSubCategories();
  ```
* **Why is it needed?**
  **Core Performance Query:**
  Tells Hibernate to run a single `LEFT JOIN` query fetching the Category table *and* their matching SubCategory child elements. This solves the N+1 SELECT query problem.
* **What happens if it is not present?**
  Spring falls back to `findAll()`, causing Hibernate to fire separate database queries for every single category row to load subcategories.
* **What do we write inside it?**
  Annotate with `@Query` using the JPQL query: `"SELECT DISTINCT c FROM Category c LEFT JOIN FETCH c.subCategories"`.

---

## 4. ProductController.java

Exposes product management APIs under `/api/product`.

### 4.1 Constructor
* **Signature:**
  ```java
  public ProductController(ProductService productService)
  ```
* **Why is it needed?**
  Injects service and ObjectMapper dependencies.
* **What happens if it is not present?**
  Boot failure or `NullPointerException`.
* **What do we write inside it?**
  Injects and assigns the product service and initializes a new Jackson `ObjectMapper`.

### 4.2 `addProduct`
* **Signature:**
  ```java
  @PreAuthorize("hasRole('SELLER')")
  @PostMapping(value = "/v1/newProduct", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ProductResponse> addProduct(
          @AuthenticationPrincipal CustomUserPrincipal principal,
          @RequestPart("productRequest") String requestStr,
          @RequestPart("jsonAttributes") String jsonAttributes,
          @RequestPart(value = "images", required = false) MultipartFile[] images) throws IOException
  ```
* **Why is it needed?**
  Exposes the multipart form data endpoint `POST /api/product/v1/newProduct`. Adding products requires sending:
  1. Text metadata (product name, price, subcategory) -> `productRequest`.
  2. Dynamic key-value attributes (specific parameters depending on product type) -> `jsonAttributes` as a raw JSON string.
  3. Physical binary files (images) -> `images` multipart file arrays.
* **What happens if it is not present?**
  Sellers cannot create new products with images or flexible specification tables.
* **What do we write inside it?**
  1. Deserialize request string to DTO: `objectMapper.readValue(requestStr, ProductRequest.class);`
  2. Parse the JSON attributes string into a Jackson `JsonNode`: `objectMapper.readTree(jsonAttributes);`
  3. Call service layer: `productService.addProduct(principal.getUserId(), request, jsonNode, images);`
  4. Return HTTP `201 Created` with response.

### 4.3 `getProductBySubCategory`
* **Signature:**
  ```java
  @GetMapping("/v1/getProductBySubCategory")
  public ResponseEntity<Page<ProductResponse>> getProductBySubCategory(@RequestParam Long subCategoryId,
          @RequestParam(defaultValue = "0") int page,
          @RequestParam(defaultValue = "10") int size)
  ```
* **Why is it needed?**
  Exposes `GET /api/product/v1/getProductBySubCategory` to retrieve paginated products belonging to a subcategory.
* **What happens if it is not present?**
  Buyers cannot view lists of products under their selected subcategories.
* **What do we write inside it?**
  Call service layer: `productService.getProductBySubCategory(subCategoryId, page, size)` and return inside `ResponseEntity.status(HttpStatus.ACCEPTED)`.

### 4.4 `getAllProducts`
* **Signature:**
  ```java
  @GetMapping("/v1/allProducts")
  public ResponseEntity<List<ProductResponse>> getAllProducts()
  ```
* **Why is it needed?**
  Exposes `GET /api/product/v1/allProducts` to pull down all products (utilized by caches or indexing scripts).
* **What happens if it is not present?**
  We cannot fetch a full dump of catalog products.
* **What do we write inside it?**
  Fetch service list: `productService.getAllProducts()` and return.

### 4.5 `getSubcategory`
* **Signature:**
  ```java
  @GetMapping("/v1/getProductVariant")
  public ResponseEntity<List<ProductResponse>> getSubcategory(@RequestParam Long productId)
  ```
* **Why is it needed?**
  Exposes `GET /api/product/v1/getProductVariant` to fetch all product variants (size, color options) for a specific product.
* **What happens if it is not present?**
  Buyers cannot see options (variants) for a selected product on the details page.
* **What do we write inside it?**
  Call service: `productService.getProductsVariantByProductId(productId)` and return.

### 4.6 `buyProduct`
* **Signature:**
  ```java
  @PostMapping("/v1/buyProduct")
  public ResponseEntity<PurchaseResponse> buyProduct(@RequestParam Long variantId, @RequestParam Long quantity)
  ```
* **Why is it needed?**
  Exposes `POST /api/product/v1/buyProduct` to perform direct purchases (simulating instant checkouts).
* **What happens if it is not present?**
  Instant "Buy Now" checkout bypasses would be unavailable.
* **What do we write inside it?**
  Call service: `productService.buyProduct(variantId, quantity)` and return.

### 4.7 `getFilteredProducts`
* **Signature:**
  ```java
  @PostMapping("/v1/filter")
  public ResponseEntity<Page<ProductResponse>> getFilteredProducts(@RequestParam Long categoryId,
          @RequestParam Long subCategoryId, @RequestParam Long minPrice, @RequestParam Long maxPrice,
          @RequestParam int page, @RequestParam int size, @RequestParam String sortBy,
          @RequestParam String direction)
  ```
* **Why is it needed?**
  Exposes `POST /api/product/v1/filter` for multi-criteria search filtering (by category, subcategory, price ranges) with sorting and pagination.
* **What happens if it is not present?**
  Buyers cannot filter products, rendering catalogs unsearchable.
* **What do we write inside it?**
  Call service: `productService.filterProducts(...)` and return.

### 4.8 `removeProduct`
* **Signature:**
  ```java
  @DeleteMapping("/v1/removeProduct")
  public ResponseEntity<String> removeProduct(@RequestParam Long productId)
  ```
* **Why is it needed?**
  Exposes `DELETE /api/product/v1/removeProduct` allowing sellers to delete products.
* **What happens if it is not present?**
  Sellers cannot remove products from sale.
* **What do we write inside it?**
  Call service: `productService.removeProducts(productId)` and return success message.

---

## 5. ProductService.java

Core business service layer containing locking, caching, and retry mechanisms.

### 5.1 Constructor
* **Signature:**
  ```java
  public ProductService(ProductRepository productRepository, SubCategoryRepository subCategoryRepository,
          ProductVariantsRepository productVariantsRepository, UserRepository userRepository)
  ```
* **Why is it needed?**
  Injects catalog repositories.
* **What happens if it is not present?**
  Compilation failure.
* **What do we write inside it?**
  Initializes repositories.

### 5.2 `addProduct`
* **Signature:**
  ```java
  @Transactional
  @CacheEvict(value = "products", allEntries = true)
  public ProductResponse addProduct(Long sellerId, ProductRequest productRequest, JsonNode jsonAttributes, MultipartFile[] images) throws IOException
  ```
* **Why is it needed?**
  Processes new product listings. It converts image uploads into database binary arrays, binds JSON attributes, saves the parent product, maps custom variants (prices, quantity, variant details), and evicts cache entries (`@CacheEvict`) so public displays reflect the new catalog entries.
* **What happens if it is not present?**
  Product additions fail.
* **What do we write inside it?**
  1. Retrieve the category and seller.
  2. Instantiate `Product`, copy details.
  3. Loop through `MultipartFile[] images` array, extract raw bytes: `img.setImage(file.getBytes())`, link the image object to the parent product, and save them in a list.
  4. Assign the parsed attributes `JsonNode`.
  5. Save product: `productRepository.save(product)`.
  6. Loop through `ProductVariantRequest` arrays, create `ProductVariants` entities, set attributes, and save using `productVariantsRepository.save(variant)`.
  7. Return a mapped response.

### 5.3 `buyProduct`
* **Signature:**
  ```java
  @Transactional
  @Retryable(retryFor = { CannotAcquireLockException.class }, maxAttempts = 3, backoff = @Backoff(delay = 500))
  public PurchaseResponse buyProduct(Long variantId, Long quantity)
  ```
* **Why is it needed?**
  **Crucial Concurrency Feature (Pessimistic Locking & Retry):**
  When two users buy the last stock item at the exact same millisecond, a race condition occurs. To prevent overselling, this method uses a **Pessimistic Write Lock** (`SELECT ... FOR UPDATE`) to block concurrent threads. If a thread times out waiting for the lock and throws `CannotAcquireLockException`, the `@Retryable` annotation intercepts it and retries the process (up to 3 attempts, waiting 500ms between attempts).
* **What happens if it is not present?**
  Concurrent purchases can result in negative stock balances or lost updates, leading to overselling.
* **What do we write inside it?**
  1. Run lock query: `productVariantsRepository.findByIdForUpdate(variantId)`.
  2. If missing, throw `404 NOT FOUND`.
  3. Validate stock: `if (productVariants.getQuantity() < quantity)` -> Throw `400 BAD REQUEST ("Insufficient stock")`.
  4. Deduct quantity: `productVariants.setQuantity(productVariants.getQuantity() - quantity);`.
  5. Build `PurchaseResponse`, resolving variant attributes using a clean jackson mapper to prevent serializing raw nodes.
  6. Return the response.

### 5.4 `getProductBySubCategory`
* **Signature:**
  ```java
  public Page<ProductResponse> getProductBySubCategory(Long subCategoryId, int page, int size)
  ```
* **Why is it needed?**
  Retrieves a paginated list of products under a subcategory.
* **What happens if it is not present?**
  Subcategory listings fail.
* **What do we write inside it?**
  1. Set up page request: `Pageable pageable = PageRequest.of(page, size)`.
  2. Query repository: `productRepository.findBySubCategoryId(subCategoryId, pageable)`.
  3. Map the page of product entities to `ProductResponse` page and return.

### 5.5 `getAllProducts`
* **Signature:**
  ```java
  @Transactional(readOnly = true)
  @Cacheable("products")
  public List<ProductResponse> getAllProducts()
  ```
* **Why is it needed?**
  Retrieves all catalog products. Uses `@Cacheable("products")` to cache catalog results for fast load times.
* **What happens if it is not present?**
  We cannot fetch all products, or we hit the database continuously for static product list queries.
* **What do we write inside it?**
  Fetch all products, map them to DTOs, and return.

### 5.6 `filterProducts`
* **Signature:**
  ```java
  public Page<ProductResponse> filterProducts(Long categoryId, Long subCategoryId, Long minPrice, Long maxPrice, int page, int size, String sortBy, String direction)
  ```
* **Why is it needed?**
  Executes dynamic filtering queries using Spring Data JPA Specifications. This builds the SQL query dynamically based on whether fields (like price or subcategory) are present in the request.
* **What happens if it is not present?**
  We would have to write separate search methods for every combination of criteria, leading to messy, unmaintainable code.
* **What do we write inside it?**
  1. Initialize Specification: `Specification<Product> spec = (root, query, cb) -> null;`
  2. If `categoryId != null`, append category join criteria.
  3. If `subCategoryId != null`, append subcategory match.
  4. If `minPrice` or `maxPrice` are provided, append price bounds.
  5. Parse sorting order and create a paginated sorting request: `Pageable pageable = PageRequest.of(page, size, Sort.by(direction, sortBy))`.
  6. Query: `productRepository.findAll(spec, pageable);`
  7. Map the result page to responses and return.

### 5.7 `getProductsVariantByProductId`
* **Signature:**
  ```java
  public List<ProductResponse> getProductsVariantByProductId(Long productId)
  ```
* **Why is it needed?**
  Exposes the service logic to list variants (sizes, colors, stock details) belonging to a specific product.
* **What happens if it is not present?**
  Cannot display size or color selection grids on product pages.
* **What do we write inside it?**
  1. Query database: `productVariantsRepository.findByProductId(productId)`.
  2. Iterate, copy attributes, prices, and map attributes JSON into clean serializable collections.
  3. Return list.

### 5.8 `removeProducts`
* **Signature:**
  ```java
  public String removeProducts(Long productId)
  ```
* **Why is it needed?**
  Executes deletion of products by ID.
* **What happens if it is not present?**
  Product deletion is unavailable.
* **What do we write inside it?**
  Call `productRepository.deleteById(productId);` and return success confirmation.

---

## 6. ProductVariantsRepository.java

A repository interface extending JpaRepository containing locking hooks.

### 6.1 `generateVariants`
* **Signature:**
  ```java
  @Modifying
  @Transactional
  @Query(value = "CALL public.generate_variants(:productId)", nativeQuery = true)
  void generateVariants(@Param("productId") Long productId);
  ```
* **Why is it needed?**
  Calls a PostgreSQL stored procedure (`generate_variants`) to dynamically auto-generate product variant grids from attributes.
* **What happens if it is not present?**
  Automated SQL variant grid generations must be run manually or written in Java loops.
* **What do we write inside it?**
  Uses the native query CALL execution.

### 6.2 `decreaseStock`
* **Signature:**
  ```java
  @Modifying
  @Transactional
  @Query("UPDATE ProductVariants v SET v.quantity = v.quantity - :qty WHERE v.id = :variantId AND v.quantity >= :qty") 
  int decreaseStock(@Param("variantId") Long variantId, @Param("qty") Long qty);
  ```
* **Why is it needed?**
  Direct database decrement operation that ensures quantity updates only happen if sufficient stock remains (`v.quantity >= :qty`).
* **What happens if it is not present?**
  Stock levels could drop below zero under high concurrent volumes.
* **What do we write inside it?**
  A update query that decreases stock while verifying the inventory limit.

### 6.3 `findByIdForUpdate`
* **Signature:**
  ```java
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT v FROM ProductVariants v WHERE v.id = :variantId")
  Optional<ProductVariants> findByIdForUpdate(@Param("variantId") Long variantId);
  ```
* **Why is it needed?**
  **Pessimistic Writing Lock:**
  Tells Hibernate to compile the query into a database-level select update: `SELECT * FROM product_variants WHERE id = ? FOR UPDATE`. This blocks other transactions from reading or updating the row until this transaction completes, eliminating double-sell race conditions.
* **What happens if it is not present?**
  Concurrent read operations will read duplicate stock numbers, causing overselling.
* **What do we write inside it?**
  Annotate the method with `@Lock(LockModeType.PESSIMISTIC_WRITE)` and specify the query.

---

## 7. SubCategoryController.java

Exposes endpoints under `/api/subcategory`.

### 7.1 `addSubCategory`
* **Signature:**
  ```java
  @PostMapping("/v1/newSubCategory")
  public ResponseEntity<SubCategoryResponse> addSubCategory(@Valid @RequestBody SubCategoryRequest subCategoryRequest)
  ```
* **Why is it needed?**
  Exposes the endpoint `POST /api/subcategory/v1/newSubCategory` to map new subcategory creations.
* **What happens if it is not present?**
  No subcategories can be created.
* **What do we write inside it?**
  Call service: `subCategoryService.addSubCategory(subCategoryRequest)` and return HTTP `201 Created`.

---

## 8. SubCategoryService.java

Handles category tree mappings.

### 8.1 `addSubCategory`
* **Signature:**
  ```java
  public SubCategoryResponse addSubCategory(SubCategoryRequest subCategoryRequest)
  ```
* **Why is it needed?**
  Validates parent category existence and saves the new subcategory entity.
* **What happens if it is not present?**
  Subcategory saves fail.
* **What do we write inside it?**
  1. Retrieve parent category: `categoryRepository.findById(...)` else throw `ResourceNotFoundException`.
  2. Create a new `SubCategory`, set values and parent entity.
  3. Save to repository: `subCategoryRepository.save(...)`.
  4. Build and return the mapping response.
