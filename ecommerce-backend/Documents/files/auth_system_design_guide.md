# Authentication Module: Exhaustive Code Walkthrough & System Design Guide

This guide provides an exhaustive, method-by-method analysis of the entire authentication infrastructure in the E-Commerce backend. For every single class and method, we document:
1. **Why it is needed** (Core purpose & architectural role)
2. **What happens if it is not present** (Errors, security risks, system failures)
3. **What do we write inside it** (Step-by-step logic and code flow)

---

## Table of Contents
1. [com.ecommerce.demo.config.SecurityConfig](#securityconfig)
2. [com.ecommerce.demo.config.JwtAuthenticationFilter](#jwtauthenticationfilter)
3. [com.ecommerce.demo.config.JwtUtil](#jwtutil)
4. [com.ecommerce.demo.config.OAuthSuccessHandler](#oauthsuccesshandler)
5. [com.ecommerce.demo.config.PasswordConfig](#passwordconfig)
6. [com.ecommerce.demo.auth.controller.AuthController](#authcontroller)
7. [com.ecommerce.demo.auth.service.UserService](#userservice)
8. [com.ecommerce.demo.auth.dto.CustomUserPrincipal](#customuserprincipal)
9. [com.ecommerce.demo.config.VerificationToken](#verificationtoken)

---


## 1. SecurityConfig.java

This class is the centralized security configuration class annotated with `@Configuration` and `@EnableWebSecurity`. It defines rules, access-control restrictions, filters, and integration settings for authentication and authorization.

### 1.1 Constructor
* **Signature:**
  ```java
  public SecurityConfig(UserService userService, JwtAuthenticationFilter jwtAuthenticationFilter, OAuthSuccessHandler oAuthSuccessHandler)
  ```
* **Why is it needed?**
  It provides dependency injection for classes that Spring Security needs during startup. It injects the `UserService` (database authentication), `JwtAuthenticationFilter` (interceptor for JWTs), and `OAuthSuccessHandler` (redirect logic after Google/GitHub login).
* **What happens if it is not present?**
  Spring Boot cannot build the configuration class because dependencies are `final` and must be initialized. If omitted, fields remain unassigned, resulting in `NullPointerException`s during runtime.
* **What do we write inside it?**
  Standard constructor assignment:
  ```java
  this.userService = userService;
  this.jwtAuthenticationFilter = jwtAuthenticationFilter;
  this.oAuthSuccessHandler = oAuthSuccessHandler;
  ```

### 1.2 `filterChain(HttpSecurity http)`
* **Signature:**
  ```java
  @Bean
  public SecurityFilterChain filterChain(HttpSecurity http) throws Exception
  ```
* **Why is it needed?**
  This defines the security checkpoint rules for all incoming HTTP requests. It configures CSRF protection, CORS handling, session lifecycle settings, exception entry points for REST APIs, URL authorization mappings, OAuth2 callbacks, and inserts the JWT validation filter in the right order.
* **What happens if it is not present?**
  Spring Security falls back to its default auto-configuration. In default mode:
  1. All REST endpoints are blocked by default.
  2. Spring attempts to prompt users with a default HTML login page (which fails for programmatic frontend/mobile clients).
  3. Session management is stateful, storing login sessions in the server's RAM.
  4. CORS is not configured, which causes frontend browsers to block all requests.
* **What do we write inside it?**
  A builder configuration containing:
  - **CSRF configuration:** Enables CSRF using a `CookieCsrfTokenRepository` but configures `.ignoringRequestMatchers()` for `/api/**` and Swagger routes, since stateless JWT requests do not use cookies and are immune to CSRF.
  - **CORS configuration:** Calls `.cors(Customizer.withDefaults())` to apply global CORS configurations defined in our `CorsConfigurationSource` bean.
  - **Session Management:** Sets policy to `SessionCreationPolicy.IF_REQUIRED`. This is a design decision that allows Spring Security's OAuth2 login to write temporary authentication state parameters to HTTP sessions, while keeping typical JSON REST API requests stateless.
  - **Exception Handling:** Configures a custom `HttpStatusEntryPoint` returning `HTTP 401 Unauthorized` for paths starting with `/api/` instead of triggering a redirect to a login HTML page.
  - **Authorize HTTP Requests:** Defines a hierarchy of endpoints:
    - Dispatcher types `FORWARD` and `ERROR` are set to `permitAll()` to allow Spring MVC internal routing.
    - Public API endpoints (like `/api/auth/v1/login`, `/api/auth/v1/register`, `/verify-email`, `/refresh`, Swagger, actuator/health) are set to `permitAll()`.
    - Protected endpoints (like `/api/cart/**`, `/api/product/**`, `/api/category/**`) require roles `ROLE_BUYER` or `ROLE_SELLER`.
    - Actuator endpoints (except `/health`) require `ROLE_ADMIN`.
    - All other requests require authentication: `.anyRequest().authenticated()`.
  - **OAuth2 Login Success Handler:** Hooks the custom success handler class: `.oauth2Login(oauth2 -> oauth2.successHandler(oAuthSuccessHandler))`.
  - **Filter Ordering:** Inserts `jwtAuthenticationFilter` before `UsernamePasswordAuthenticationFilter.class` so that JWT token verification happens first: `.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)`.

### 1.3 `sessionRegistry()`
* **Signature:**
  ```java
  @Bean
  public SessionRegistry sessionRegistry()
  ```
* **Why is it needed?**
  It initializes a `SessionRegistry` bean that monitors active HTTP sessions. It is necessary if the application needs to control concurrent login limits or manage session lifecycles programmatically.
* **What happens if it is not present?**
  If concurrent session limiting configurations (like `.maximumSessions(1)`) are added to the Security Filter Chain, Spring Boot will throw a bean resolution exception at startup.
* **What do we write inside it?**
  ```java
  return new SessionRegistryImpl();
  ```
  This returns standard in-memory tracking of active HTTP sessions.

### 1.4 `authenticationManager(AuthenticationConfiguration configuration)`
* **Signature:**
  ```java
  @Bean
  public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception
  ```
* **Why is it needed?**
  The `AuthenticationManager` is the core Spring Security interface responsible for authenticating credentials. During manual login, we call `authenticationManager.authenticate(...)`. We register this method as a Spring Bean so it can be injected into `AuthController.java`.
* **What happens if it is not present?**
  We cannot inject `AuthenticationManager` into `AuthController`, making it impossible to perform standard password validation via Spring's internal authentication provider framework.
* **What do we write inside it?**
  ```java
  return configuration.getAuthenticationManager();
  ```
  It queries Spring's internal authentication configurations and returns the configured manager.

### 1.5 `corsConfigurationSource()`
* **Signature:**
  ```java
  @Bean
  public org.springframework.web.cors.CorsConfigurationSource corsConfigurationSource()
  ```
* **Why is it needed?**
  Browsers enforce the Same-Origin Policy. Since the frontend (e.g. React running on `localhost:3000`) runs on a different port than the backend (`localhost:8081`), the browser will block requests unless the backend explicitly declares it permits them.
* **What happens if it is not present?**
  Web applications will fail to talk to the backend, resulting in `CORS block` errors in the browser console.
* **What do we write inside it?**
  We create a `CorsConfiguration` object:
  1. Map the permitted domains using the allowed-origins list configured in `application.properties` (`allowedOrigins`).
  2. Set allowed HTTP verbs: `GET`, `POST`, `PUT`, `DELETE`, `OPTIONS`.
  3. Set allowed headers: `Authorization` and `Content-Type`.
  4. Enable credentials support: `configuration.setAllowCredentials(true)` (enables transmission of cookies and authorization headers).
  5. Bind this config to all routes: `source.registerCorsConfiguration("/**", configuration)` and return it.

---

## 2. JwtAuthenticationFilter.java

This component acts as an HTTP filter intercepting every request. It inherits from `OncePerRequestFilter` to guarantee single-execution per request lifecycle.

### 2.1 Constructor
* **Signature:**
  ```java
  public JwtAuthenticationFilter(JwtUtil jwtUtil)
  ```
* **Why is it needed?**
  It injects our helper class `JwtUtil` using constructor injection.
* **What happens if it is not present?**
  The filter cannot call utility methods like `validateToken` and `getAuthentication`, resulting in compilation or startup failures.
* **What do we write inside it?**
  ```java
  this.jwtUtil = jwtUtil;
  ```

### 2.2 `doFilterInternal(HttpServletRequest, HttpServletResponse, FilterChain)`
* **Signature:**
  ```java
  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
          throws ServletException, IOException
  ```
* **Why is it needed?**
  It extracts the JSON Web Token from the `Authorization` header, mathematically verifies its integrity, extracts user details (username and roles), and assigns them to Spring's thread-local security context (`SecurityContextHolder`). This authenticates the user for downstream endpoints.
* **What happens if it is not present?**
  No JWT tokens will be read from HTTP requests. Spring Security will treat every API request as anonymous, blocking access to all secured routes and causing HTTP 403 Forbidden errors.
* **What do we write inside it?**
  1. Read the authorization header: `String header = request.getHeader("Authorization");`
  2. Validate formatting: Check if `header != null && header.startsWith("Bearer ")`.
  3. Extract the clean token string: `String token = header.substring(7);`
  4. Under a `try-catch` block, validate the token: `if (jwtUtil.validateToken(token))`
  5. Fetch user authentication details from the token: `CustomUserPrincipal principal = jwtUtil.getAuthentication(token);`
  6. Package the principal inside a Spring token:
     ```java
     UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
             principal, null, principal.getAuthorities());
     ```
  7. Save the authentication object to Spring Security:
     ```java
     SecurityContextHolder.getContext().setAuthentication(auth);
     ```
  8. Handle exceptions:
     - `ExpiredJwtException`: Log, set HTTP status to `401 Unauthorized`, write JSON `{"error":"Token Expired"}`, and terminate request processing (prevent calling `chain.doFilter`).
     - `SignatureException` / `MalformedJwtException`: Log, set HTTP status to `401 Unauthorized`, write JSON `{"error":"Invalid Token"}`, and terminate.
  9. Pass the request forward in the filter chain: `chain.doFilter(request, response);` at the very end of the method.

---

## 3. JwtUtil.java

A component class used to generate, parse, and validate JSON Web Tokens (JWT) using the `io.jsonwebtoken` library.

### 3.1 `generateToken(UserDetails userDetails, Long userId)`
* **Signature:**
  ```java
  public String generateToken(UserDetails userDetails, Long userId)
  ```
* **Why is it needed?**
  It builds a signed Access JWT token representing a successfully logged-in user. It encodes key identity claims (username, user ID, user roles, token type, issue time, and expiration time) into a single compact string returned to the client frontend.
* **What happens if it is not present?**
  The backend cannot generate authentication tokens after successful logins, rendering stateless authentication impossible.
* **What do we write inside it?**
  It uses the builder pattern from `Jwts`:
  1. Stream the user authorities and convert them to a list of role strings: `List<String> roles`.
  2. Set subject to the user's email: `setSubject(userDetails.getUsername())`.
  3. Write claims:
     - `claim("roles", roles)`
     - `claim("type", "ACCESS")`
     - `claim("userId", userId)`
  4. Set the issue date (`setIssuedAt(new Date())`) and short-lived expiry date (`setExpiration(new Date(System.currentTimeMillis() + AppConstants.SHORT_EXPIRATION))`).
  5. Cryptographically sign the token using HMAC-SHA-256 with the secret key byte representation: `signWith(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)`.
  6. Return the compact token string: `.compact();`

### 3.2 `generateRefreshToken(UserDetails userDetails, Long userId)`
* **Signature:**
  ```java
  public String generateRefreshToken(UserDetails userDetails, Long userId)
  ```
* **Why is it needed?**
  It generates a long-lived Refresh Token. Because Access Tokens expire quickly for safety, Refresh Tokens let users request a new Access Token without needing to re-enter credentials.
* **What happens if it is not present?**
  Users will be logged out of the application every time their short-lived access token expires (e.g., every 15 minutes), creating a frustrating user experience.
* **What do we write inside it?**
  Identical structure to `generateToken` with two changes:
  1. Set the claim `"type"` to `"REFRESH"`.
  2. Set the expiration date using the long expiration constant: `AppConstants.LONG_EXPIRATION` (e.g. 7 to 30 days).

### 3.3 `validateToken(String token)`
* **Signature:**
  ```java
  public boolean validateToken(String token)
  ```
* **Why is it needed?**
  It checks if the token is valid, has not expired, and contains the correct `"ACCESS"` type claim.
* **What happens if it is not present?**
  The backend would accept any expired, forged, or refresh token as a valid access token, opening critical security loopholes.
* **What do we write inside it?**
  1. Build a parser using the signing key, parse the token, and get its body:
     ```java
     Claims claims = Jwts.parserBuilder()
             .setSigningKey(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)))
             .build()
             .parseClaimsJws(token)
             .getBody();
     ```
  2. Extract the type claim: `String type = claims.get("type", String.class);`
  3. Validate type and check expiration time: `return "ACCESS".equals(type) && claims.getExpiration().after(new Date());`

### 3.4 `validateRefreshToken(String token)`
* **Signature:**
  ```java
  public boolean validateRefreshToken(String token)
  ```
* **Why is it needed?**
  It verifies that the token passed to the refresh endpoint is a valid, unexpired token of type `"REFRESH"`.
* **What happens if it is not present?**
  An attacker could send a normal Access Token to the refresh endpoint to obtain new access tokens, bypassing short expiration constraints, or submit expired refresh tokens.
* **What do we write inside it?**
  Wrap validation logic in a `try-catch` block to handle signature or parse failures gracefully:
  1. Parse the token claims.
  2. Check if type matches `"REFRESH"` and the expiration is in the future.
  3. Return `true` if valid, catch all exceptions and return `false`.

### 3.5 `getAuthentication(String token)`
* **Signature:**
  ```java
  public CustomUserPrincipal getAuthentication(String token)
  ```
* **Why is it needed?**
  It decodes the JWT and maps it to a Spring Security compatible principal object. We extract the username, user ID, and list of roles to assemble a `CustomUserPrincipal` containing roles that Spring Security uses for URL access checks (e.g., `.hasRole("BUYER")`).
* **What happens if it is not present?**
  Even if a token is valid, Spring Security would not know who the user is (username/email, DB ID) or what permissions/roles they have, leaving Spring Security unable to perform role-based access checks.
* **What do we write inside it?**
  1. Parse the JWT claims using the secret key.
  2. Extract `"userId"`, `"roles"`, and the subject (`username`).
  3. Stream and map the `roles` list of strings into Spring Security's `SimpleGrantedAuthority` objects.
  4. Return a new `CustomUserPrincipal(username, "", authorities, userId)`.

---

## 4. OAuthSuccessHandler.java

A component class that implements `AuthenticationSuccessHandler`. It handles post-login logic specifically for OAuth2 providers (Google/GitHub).

### 4.1 Constructor
* **Signature:**
  ```java
  public OAuthSuccessHandler(JwtUtil jwtUtil, UserService userService, UserRepository userRepository)
  ```
* **Why is it needed?**
  It injects the dependencies required to process the user after successful Google/GitHub authentication: `JwtUtil` (for generating JWTs), `UserService` (to process or create OAuth user in DB), and `UserRepository` (to fetch the user ID).
* **What happens if it is not present?**
  The success handler cannot generate tokens or interact with the database, causing server failures upon successful OAuth redirects.
* **What do we write inside it?**
  Standard constructor assignment:
  ```java
  this.jwtUtil = jwtUtil;
  this.userService = userService;
  this.userRepository = userRepository;
  ```

### 4.2 `onAuthenticationSuccess(HttpServletRequest, HttpServletResponse, Authentication)`
* **Signature:**
  ```java
  @Override
  public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
          throws IOException
  ```
* **Why is it needed?**
  This handler runs immediately after Google/GitHub authenticates the user. Since the user authenticated via OAuth2 (which creates a temporary stateful server session by default), we must:
  1. Extract their email address.
  2. Register or fetch them in our database.
  3. Generate our application's JWT access and refresh tokens.
  4. **Crucial:** Clear the temporary Spring Security context and invalidate the HTTP session to keep our API stateless.
  5. Redirect the client back to the frontend with the JWT tokens in query parameters.
* **What happens if it is not present?**
  The user remains authenticated inside a temporary stateful HTTP session on the server. The client frontend never receives the JWT tokens, preventing it from performing authorized API requests.
* **What do we write inside it?**
  1. Cast `authentication.getPrincipal()` to `OAuth2User`.
  2. Retrieve the user's email: `String email = oauthUser.getAttribute("email");`.
  3. Process user provisioning (load or auto-create if missing): `UserDetails userDetails = userService.processOAuthPostLogin(email);`.
  4. Retrieve the database record: `User user = userRepository.findByEmail(email);`.
  5. Generate access and refresh tokens:
     ```java
     String accessToken = jwtUtil.generateToken(userDetails, user.getId());
     String refreshToken = jwtUtil.generateRefreshToken(userDetails, user.getId());
     ```
  6. **Clear Security Context:** Call `SecurityContextHolder.clearContext();` to ensure the next incoming API request must authenticate via JWT.
  7. **Invalidate Session:** Fetch the active session via `request.getSession(false)` and call `session.invalidate()` to purge the temporary OAuth2 state session from memory.
  8. Redirect the user back to the frontend with query parameters containing the tokens: `response.sendRedirect(redirectUrl + accessToken + "&refreshToken=" + refreshToken);`.

---

## 5. PasswordConfig.java

A configuration class that separates the hashing algorithms from the main security configuration.

### 5.1 `passwordEncoder()`
* **Signature:**
  ```java
  @Bean
  public PasswordEncoder passwordEncoder()
  ```
* **Why is it needed?**
  It registers a `PasswordEncoder` bean (using `BCryptPasswordEncoder`) used to cryptographically hash user passwords.
  *Why separate it from `SecurityConfig`?* Because `SecurityConfig` depends on `UserService` (to load users), and `UserService` depends on `PasswordEncoder` (to register users). If the password encoder bean was declared in `SecurityConfig`, it would create a **Circular Dependency Loop** (SecurityConfig -> UserService -> PasswordEncoder -> SecurityConfig), causing the application to crash on startup.
* **What happens if it is not present?**
  The application fails to start because `UserService` cannot resolve its `PasswordEncoder` dependency. If resolved using raw configurations, passwords would be stored in plain text, which is an unacceptable security risk.
* **What do we write inside it?**
  ```java
  return new BCryptPasswordEncoder();
  ```
  This creates a secure BCrypt hashing utility using a default work factor of 10.

---

## 6. AuthController.java

Exposes the REST API controllers for registration, manual login, token refresh, and email verification under the base path `/api/auth`.

### 6.1 Constructor
* **Signature:**
  ```java
  public AuthController(AuthenticationManager authenticationManager, UserService userService,
          UserRepository userRepository, JwtUtil jwtUtil, SecurityConfig securityConfig,
          TokenRepository tokenRepository)
  ```
* **Why is it needed?**
  It injects all necessary components to authenticate, register, or verify users using constructor injection.
* **What happens if it is not present?**
  Spring cannot construct the controller bean, resulting in startup failure.
* **What do we write inside it?**
  Standard constructor assignment.

### 6.2 `registerUser(RegisterRequest)`
* **Signature:**
  ```java
  @PostMapping(value = "/v1/register", consumes = "application/json", produces = "application/json")
  @RateLimiter(name = "authRateLimiter", fallbackMethod = "registerFallback")
  public ResponseEntity<?> registerUser(@Valid @RequestBody RegisterRequest registerRequest)
  ```
* **Why is it needed?**
  Exposes the HTTP endpoint `POST /api/auth/v1/register` for registering new buyer accounts. It maps incoming JSON request bodies to `RegisterRequest` objects.
* **What happens if it is not present?**
  Manual registration is impossible.
* **What do we write inside it?**
  1. Call the user service: `userService.register(registerRequest, "BUYER");`
  2. Return a success response: `return ResponseEntity.ok("User register Successfully");`.

### 6.3 `registerFallback(RegisterRequest, RequestNotPermitted)`
* **Signature:**
  ```java
  public ResponseEntity<?> registerFallback(RegisterRequest request, RequestNotPermitted ex)
  ```
* **Why is it needed?**
  Acts as a rate limiter fallback method. When a client triggers the register route too fast (violating the Resilience4j `authRateLimiter` rule), this method handles the exception gracefully instead of throwing a generic server crash page.
* **What happens if it is not present?**
  Rate limit violations will cause raw `RequestNotPermitted` exceptions to bubble up, generating unhandled HTTP 500 error pages.
* **What do we write inside it?**
  Log a warning message and return an HTTP `429 Too Many Requests` status with a body message: `"Too Many Requests. Please try again later."`.

### 6.4 `loginFallback(LoginRequest, RequestNotPermitted)`
* **Signature:**
  ```java
  public ResponseEntity<?> loginFallback(LoginRequest request, RequestNotPermitted ex)
  ```
* **Why is it needed?**
  Protects the login endpoint from automated brute force attacks by rate limiting request frequency.
* **What happens if it is not present?**
  Brute force tools can crash or compromise the service through high-volume login attempts.
* **What do we write inside it?**
  Log a warning containing the target email and return an HTTP `429 Too Many Requests` status.

### 6.5 `login(LoginRequest)`
* **Signature:**
  ```java
  @PostMapping("/v1/login")
  @RateLimiter(name = "authRateLimiter", fallbackMethod = "loginFallback")
  public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request)
  ```
* **Why is it needed?**
  Exposes the login endpoint `POST /api/auth/v1/login`. It validates user credentials, checks status, and responds with JWT access and refresh tokens.
* **What happens if it is not present?**
  Manual login via email/password is impossible.
* **What do we write inside it?**
  1. Delegate credential verification to Spring's manager:
     ```java
     Authentication authentication = authenticationManager.authenticate(
             new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword()));
     ```
  2. Load user details: `UserDetails userDetails = userService.loadUserByUsername(request.getEmail());`
  3. Load user entity to retrieve database ID: `User user = userService.findByEmail(request.getEmail());`
  4. Generate access and refresh tokens:
     ```java
     String accessToken = jwtUtil.generateToken(userDetails, user.getId());
     String refreshToken = jwtUtil.generateRefreshToken(userDetails, user.getId());
     ```
  5. Create response: `AuthenticationResponse response = new AuthenticationResponse(accessToken, refreshToken, user.getId());`
  6. Return `ResponseEntity.ok(response);`
  7. Catch `BadCredentialsException` explicitly and return HTTP `401 Unauthorized` with a generic message `"Invalid email or password"` to prevent user enumeration attacks.
  8. Catch generic exceptions and return HTTP `500` error status.

### 6.6 `refresh(Map<String, String>)`
* **Signature:**
  ```java
  @PostMapping("/v1/refresh")
  public ResponseEntity<?> refresh(@RequestBody Map<String, String> request)
  ```
* **Why is it needed?**
  Exposes the token renewal endpoint `POST /api/auth/v1/refresh`. When an access token expires, the client sends the long-lived refresh token here to receive a new access token without needing to prompt the user for password credentials.
* **What happens if it is not present?**
  The user will be logged out of their session every time their access token expires (e.g. every 15 minutes).
* **What do we write inside it?**
  1. Extract refresh token: `String refreshToken = request.get("refreshToken");`
  2. Validate format and expiration: `if (jwtUtil.validateRefreshToken(refreshToken))`
  3. Resolve username from token: `String username = jwtUtil.getAuthentication(refreshToken).getUsername();`
  4. Load user details: `UserDetails userDetails = userService.loadUserByUsername(username);`
  5. Fetch user ID: `User user = userService.findByEmail(username);`
  6. Generate a new access token: `String newAccessToken = jwtUtil.generateToken(userDetails, user.getId());`
  7. Return HTTP `200 OK` with the new token: `return ResponseEntity.ok(new AuthenticationResponse(newAccessToken));`
  8. If invalid, return HTTP `403 Forbidden` with `"Invalid or expired refresh token"`.

### 6.7 `oauthSuccess(String, String)`
* **Signature:**
  ```java
  @GetMapping("/v1/oauth-success")
  public ResponseEntity<?> oauthSuccess(@RequestParam String accessToken, @RequestParam String refreshToken)
  ```
* **Why is it needed?**
  Provides a bridge endpoint `/api/auth/v1/oauth-success`. After social login redirect, the client application retrieves the generated access and refresh tokens.
* **What happens if it is not present?**
  The frontend client cannot parse and load the generated tokens from the redirect query parameters safely.
* **What do we write inside it?**
  Create an `AuthenticationResponse`, set the tokens, and return them as a JSON response inside `ResponseEntity.ok`.

### 6.8 `verifyEmail(String)`
* **Signature:**
  ```java
  @GetMapping("/verify-email")
  public ResponseEntity<?> verifyEmail(@RequestParam("token") String token)
  ```
* **Why is it needed?**
  Exposes the endpoint `GET /api/auth/verify-email?token=...` called when a user clicks the registration verification link sent to their email.
* **What happens if it is not present?**
  We cannot activate user accounts or confirm that the email used during manual registration is valid and owned by the registerer.
* **What do we write inside it?**
  1. Look up the verification token: `VerificationToken verificationToken = tokenRepository.findByToken(token);`
  2. If missing, return HTTP `400 Bad Request` with `"Invalid verification token."`.
  3. Check expiration: `if (verificationToken.getExpiryDate().isBefore(LocalDateTime.now()))`. If expired, return HTTP `400 Bad Request`.
  4. If valid, load the associated user, set `emailVerified = true`, and save the user.
  5. **Prevent Replay Attacks:** Delete the token from database: `tokenRepository.delete(verificationToken);`
  6. Return HTTP `200 OK` with `"Email verified successfully! You can now log in."`.

---

## 7. UserService.java

A service bean that implements Spring's `UserDetailsService`. It contains the transactional business logic for user accounts.

### 7.1 Constructor
* **Signature:**
  ```java
  public UserService(UserRepository userRepository, RoleRepository roleRepository, PasswordEncoder passwordEncoder,
          TokenRepository tokenRepository, MailSender mailSender)
  ```
* **Why is it needed?**
  Injects database repository layers, password hashing configurations, and email service dependencies using constructor injection.
* **What happens if it is not present?**
  Spring cannot build the user service bean.
* **What do we write inside it?**
  Standard constructor assignment.

### 7.2 `register(RegisterRequest, String)`
* **Signature:**
  ```java
  @Transactional
  public void register(RegisterRequest request, String roleName)
  ```
* **Why is it needed?**
  Performs duplicate email checks, hashes passwords, maps address properties, registers the database user record, generates an email verification token, and dispatches the confirmation email.
* **What happens if it is not present?**
  User accounts cannot be securely registered, risking duplicate emails, unhashed passwords, and unverified users in the database.
* **What do we write inside it?**
  1. Check duplicate email: `if (userRepository.findByEmail(request.getEmail()) != null)` -> Throw `UserAlreadyExistsException`.
  2. Look up target database role: `Role customerRole = roleRepository.findByRoleName(roleName);`.
  3. Create a new `User` entity, copying fields:
     - Hashing password: `user.setPassword(passwordEncoder.encode(request.getPassword()));`
     - Set status: `UserStatus.PENDING` for role "SELLER", `UserStatus.APPROVED` for "BUYER".
     - Set `emailVerified = false` and link roles.
  4. Handle address nesting mapping: Iterate through addresses and link each address to the user object, then call `userRepository.save(user)`.
  5. Generate a UUID token: `String token = UUID.randomUUID().toString();`
  6. Create a `VerificationToken` object, set the expiry date to `now + 15 minutes`, link it to the user, and save it.
  7. Construct a `SimpleMailMessage` containing the verification link and send it via `mailSender.send(mailMessage)`.

### 7.3 `loadUserByUsername(String)`
* **Signature:**
  ```java
  @Override
  @Transactional
  public UserDetails loadUserByUsername(String email) throws UsernameNotFoundException
  ```
* **Why is it needed?**
  Required by Spring Security's `UserDetailsService` interface. Spring Security calls this method internally to load username, password, and authorities from the database when evaluating login credentials.
* **What happens if it is not present?**
  Spring Security cannot load user data to check credentials, causing all manual logins to fail.
* **What do we write inside it?**
  1. Query database: `User user = userRepository.findByEmail(email);`
  2. If missing, throw `UsernameNotFoundException("User not found")`.
  3. **Performance Optimization:** Call `org.hibernate.Hibernate.initialize(user.getRoles());` to fetch roles eagerly inside the transaction, avoiding `LazyInitializationException` outside of it.
  4. Stream user roles to a string array.
  5. Build and return Spring Security's built-in `UserDetails` representation:
     ```java
     return org.springframework.security.core.userdetails.User.builder()
             .username(user.getEmail())
             .password(user.getPassword())
             .disabled(!user.isEnabled())
             .roles(rolesArray).build();
     ```

### 7.4 `processOAuthPostLogin(String)`
* **Signature:**
  ```java
  @Transactional
  public UserDetails processOAuthPostLogin(String email)
  ```
* **Why is it needed?**
  When users log in using Google or GitHub, the authentication is handled by the social provider. However, the application database needs a corresponding user record to link orders, carts, and addresses. This method handles user lookup and registration specifically for social logins.
* **What happens if it is not present?**
  Social login succeeds at the provider level, but the application cannot link data or map user roles, causing downstream database operations to fail.
* **What do we write inside it?**
  1. Search for the user: `User user = userRepository.findByEmail(email);`
  2. If user does not exist:
     - Find or create the `"BUYER"` role.
     - Instantiate a new `User` entity.
     - Set email to the Google email.
     - **The OAuth Conundrum Fix:** Generate a random placeholder string for the mandatory `mobileNumber` field, and a random secure password (since Google/GitHub does not provide these values).
     - Save the new user record.
  3. Force Hibernate initialization of roles.
  4. Build and return the Spring Security `UserDetails` representation of the user.

### 7.5 `findByEmail(String)`
* **Signature:**
  ```java
  @Transactional(readOnly = true)
  public User findByEmail(String email)
  ```
* **Why is it needed?**
  It is a helper method to retrieve the raw database `User` entity by email.
* **What happens if it is not present?**
  Other components must call the repository layer directly, violating layering patterns.
* **What do we write inside it?**
  `return userRepository.findByEmail(email);`

---

## 8. CustomUserPrincipal.java

An extension class representing the authenticated user principal stored inside the Spring Security Context.

* **Extends:** `org.springframework.security.core.userdetails.User`
* **Why is it needed?**
  Spring Security's default principal class contains only username, password, and authorities. It does not contain the database primary key ID (`userId`). By extending the class to include `userId`, we avoid querying the database to find the user's primary key during subsequent HTTP requests.
* **What happens if it is not present?**
  The application must query the database by email on every single authorized request just to retrieve the user's ID for linking orders, carts, or profile queries.
* **What do we write inside it?**
  1. Declare a private final field: `Long userId`.
  2. Call `super(...)` inside the constructors to initialize standard fields.
  3. Assign the custom field: `this.userId = userId;`.
  4. Expose the getter: `public Long getUserId() { return userId; }`.

---

## 9. VerificationToken.java

An entity class that models the temporary email verification codes saved in the database.

* **Why is it needed?**
  It maps the verification token string to a specific `User` entity and records an expiration date (`expiryDate`) to enforce temporary link validity.
* **What happens if it is not present?**
  We cannot store, query, or check the expiration of sent verification tokens, making secure registration confirmation impossible.
* **What do we write inside it?**
  1. Declare `@Id` generated column.
  2. Set field `String token`.
  3. Declare a `@OneToOne` mapping: `private User user;` link to user.
  4. Declare `private LocalDateTime expiryDate;`.
  5. Standard getters, setters, and calculation logic.
