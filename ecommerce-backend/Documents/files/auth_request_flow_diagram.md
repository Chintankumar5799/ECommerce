# Authentication Request Flow — Deep Dive

This document breaks down every authentication endpoint in the e-commerce backend. Each section explains **what happens step-by-step**, **answers your questions in simple language**, and **flags improvements**.

> All code references link directly to the source files so you can jump in and read alongside.

![Authentication Request Flow Diagram](file:///c:/E_Commerce/ecommerce-backend/Documents/flow%20png/auth_request_flows.png)

---

## Table of Contents

1. [How a Request Travels Through Spring Security](#0-how-a-request-travels-through-spring-security)
2. [POST /v1/register](#1-post-v1register)
3. [POST /v1/login](#2-post-v1login)
4. [POST /v1/refresh](#3-post-v1refresh)
5. [GET /v1/oauth-success](#4-get-v1oauth-success)
6. [GET /verify-email](#5-get-verify-email)
7. [OAuth Success Handler](#6-oauth-success-handler)
8. [SecurityConfig — The Rulebook](#7-securityconfig--the-rulebook)
9. [JwtAuthenticationFilter — The Gatekeeper](#8-jwtauthenticationfilter--the-gatekeeper)
10. [Consolidated Improvement Tracker](#9-consolidated-improvement-tracker)

---

## 0. How a Request Travels Through Spring Security

Before we look at individual endpoints, it's important to understand **the journey every HTTP request takes** before it reaches your controller.

Think of it like airport security — every passenger (request) must pass through multiple checkpoints (filters) before they can board the plane (reach the controller).

```
Client (Postman / React)
       │
       ▼
┌─────────────────────────────┐
│  1. CORS Filter             │  ← Checks: Is this frontend allowed to talk to me?
├─────────────────────────────┤
│  2. CSRF Filter             │  ← Checks: Is this a cross-site forgery attack?
│     (disabled for /api/**)  │     (We disable it for stateless JWT APIs)
├─────────────────────────────┤
│  3. JwtAuthenticationFilter │  ← Checks: Does the Authorization header have
│     (our custom filter)     │     a valid JWT? If yes → set user identity.
├─────────────────────────────┤
│  4. Authorization Check     │  ← Checks: Does this user have the right ROLE
│     (from SecurityConfig)   │     to access this endpoint?
├─────────────────────────────┤
│  5. Your @RestController    │  ← Finally! Your business logic runs here.
└─────────────────────────────┘
```

**Key Point:** The [SecurityConfig.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/SecurityConfig.java) class defines all these rules — which filters to apply, which endpoints are public, which require specific roles, etc. The `.addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)` line (line 115) tells Spring to run our JWT filter **before** it tries its own default username/password check.

---

## 1. POST `/v1/register`

**Purpose:** Create a new user account.

**Source Files:**
- Controller: [AuthController.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java) → [registerUser](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L64-L69)
- Service: [UserService.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/service/UserService.java) → [register](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/service/UserService.java#L61-L115)
- DTO: [RegisterRequest.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/dto/RegisterRequest.java)

### Step-by-Step Flow

```
Client sends POST /api/auth/v1/register with JSON body
       │
       ▼
  ┌─ @Valid triggers Bean Validation ─┐
  │  • @Email on email                │
  │  • @NotBlank on email, password   │
  │  • @Pattern on password (8-14     │
  │    chars, uppercase, lowercase,   │
  │    special character)             │
  │  • @NotNull on address            │
  │  If ANY fail → 400 Bad Request    │
  └───────────────────────────────────┘
       │ (validation passed)
       ▼
  Controller calls: userService.register(request, "BUYER")
       │
       ▼
  ┌─ Service Layer ──────────────────────────────┐
  │                                              │
  │  1. Check if email already exists in DB      │
  │     → If yes, throw UserAlreadyExistsException│
  │                                              │
  │  2. Fetch the "BUYER" role from Role table   │
  │     (roles are pre-seeded in DB)             │
  │                                              │
  │  3. Build a new User entity:                 │
  │     • email, mobileNumber                    │
  │     • password → BCrypt encoded              │
  │     • enabled = true                         │
  │     • emailVerified = false                  │
  │     • status = APPROVED (for buyers)         │
  │       status = PENDING (for sellers)         │
  │     • roles = [BUYER]                        │
  │     • address = from request                 │
  │                                              │
  │  4. Save user to DB                          │
  │                                              │
  │  5. Generate a UUID verification token       │
  │     • Create VerificationToken entity        │
  │     • Set 15-minute expiry                   │
  │     • Save to DB                             │
  │                                              │
  │  6. Send verification email via              │
  │     SimpleMailMessage with the link:         │
  │     /api/auth/verify-email?token=<uuid>      │
  └──────────────────────────────────────────────┘
       │
       ▼
  Return 200: "User register Successfully"
```

### Q&A

**Q: What does `@Valid` do?**
> When you put `@Valid` before `@RequestBody`, Spring automatically checks all the annotations on the DTO fields (`@Email`, `@NotBlank`, `@Pattern`, etc.) *before* your controller method even runs. If any check fails, Spring immediately returns `400 Bad Request` with the error messages — your controller code never executes. Think of it as a bouncer checking IDs at the door.

**Q: Can we also verify mobile number uniqueness?**
> Yes, and you should. The `User` entity already has `@UniqueConstraint(columnNames = "mobile_number")` at the DB level, which will throw an ugly SQL exception if a duplicate is inserted. But it's better to add an explicit check in the service layer (just like you do for email) to return a clean error message. This prevents multiple accounts sharing one phone number, which is important if you plan to add OTP-based login later.

**Q: Should roles come from `.env` or a Java Enum?**
> **Java Enum is better.** Roles like `BUYER`, `SELLER`, `ADMIN` are tightly coupled to your code logic — you write `hasRole("BUYER")` in SecurityConfig, you check `"SELLER"` in if-conditions, etc. If someone changes a `.env` value to `"buyer"` (lowercase), everything silently breaks. An Enum (`AppConstants` or a proper `enum RoleType`) gives you compile-time safety. Your [AppConstants.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/dto/AppConstants.java) already does this correctly with `ROLE_BUYER`, `ROLE_SELLER`, `ROLE_ADMIN`.

**Q: What is RateLimiter and what does `registerFallback` do?**
> **RateLimiter** prevents abuse. Imagine someone writes a script that calls `/v1/register` 10,000 times per second — this could crash your server or flood your database. The `@RateLimiter` annotation (from Resilience4j library) limits how many requests a user can make in a time window.
>
> **How it works internally (Token Bucket Algorithm):**
> - Each user (tracked by IP or identifier) gets a "bucket" with a fixed number of tokens (say 5).
> - Every API call costs 1 token.
> - Tokens refill at a steady rate (say 1 per second).
> - If the bucket is empty → Resilience4j throws `RequestNotPermitted` exception.
>
> **What happens without a fallback:** The user sees a messy `500 Internal Server Error` with a Java stack trace.
>
> **What `registerFallback` does:** It catches that `RequestNotPermitted` exception and returns a clean `429 Too Many Requests` response instead. The method signature must match the original method's parameters plus the exception type — that's how Resilience4j knows to route to it.

**Q: In VerificationToken class, what is `targetEntity = User.class` and `fetch = EAGER`?**
> Looking at [VerificationToken.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/VerificationToken.java#L23-L25):
> ```java
> @OneToOne(targetEntity = User.class, fetch = FetchType.EAGER)
> private User user;
> ```
> - **`targetEntity = User.class`** — Tells Hibernate: "The other side of this relationship is the `User` entity." In this case it's redundant because the field type (`User user`) already tells Hibernate the target. But it makes the code more explicit and is helpful when the field type is an interface or abstract class.
> - **`fetch = FetchType.EAGER`** — Tells Hibernate: "Whenever you load a VerificationToken from the DB, **immediately also load the linked User** in the same query." The alternative is `LAZY`, which means "don't load the User until someone calls `getUser()`." We use EAGER here because every time we load a verification token, we **always** need the user (to verify them), so it saves a separate DB call.

---

## 2. POST `/v1/login`

**Purpose:** Authenticate a user and return JWT access + refresh tokens.

**Source Files:**
- Controller: [AuthController.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java) → [login](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L83-L118)
- Service: [UserService.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/service/UserService.java) → [loadUserByUsername](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/service/UserService.java#L117-L138)
- JWT: [JwtUtil.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java) → [generateToken](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java#L37-L52)

### Step-by-Step Flow

```
Client sends POST /api/auth/v1/login with { email, password }
       │
       ▼
  @Valid checks LoginRequest
  (email format + password min 8 chars)
       │
       ▼
  ┌─ Step 1: Authenticate ────────────────────────────────────┐
  │                                                           │
  │  authenticationManager.authenticate(                      │
  │      new UsernamePasswordAuthenticationToken(email, pwd)  │
  │  )                                                        │
  │                                                           │
  │  This is Spring Security's built-in login mechanism.      │
  │  Behind the scenes, it:                                   │
  │  a) Calls loadUserByUsername(email) to find the user      │
  │  b) Compares the given password with the BCrypt hash      │
  │  c) If mismatch → throws BadCredentialsException          │
  │  d) If match → returns an Authentication object           │
  └───────────────────────────────────────────────────────────┘
       │ (authenticated)
       ▼
  ┌─ Step 2: Load User Details ──────────────┐
  │                                          │
  │  userService.loadUserByUsername(email)   │
  │  → Loads user from DB                    │
  │  → Hibernate.initialize(roles) to force  │
  │    loading the roles collection          │
  │  → Builds Spring's UserDetails object    │
  │    with username, password, roles        │
  │                                          │
  │  userService.findByEmail(email)          │
  │  → Loads same user again (redundant!)    │
  │  → Gets the userId                       │
  └──────────────────────────────────────────┘
       │
       ▼
  ┌─ Step 3: Generate Tokens (JwtUtil) ──────────────────────────────┐
  │                                                                  │
  │  Access Token (short-lived: ~100 minutes):                       │
  │  ┌──────────────────────────────────────────────────────────┐    │
  │  │  Header:  { alg: HS256 }                                │    │
  │  │  Payload: {                                              │    │
  │  │    sub: "user@email.com",     ← username (subject)      │    │
  │  │    roles: ["ROLE_BUYER"],     ← user's roles            │    │
  │  │    type: "ACCESS",            ← token type              │    │
  │  │    userId: 42,                ← user's DB id            │    │
  │  │    iat: 1690000000,           ← issued at               │    │
  │  │    exp: 1690006000            ← expires at              │    │
  │  │  }                                                      │    │
  │  │  Signature: HMAC-SHA256(header + payload, secret)       │    │
  │  └──────────────────────────────────────────────────────────┘    │
  │                                                                  │
  │  Refresh Token (long-lived: ~4.2 days):                          │
  │  Same structure but: type = "REFRESH",                           │
  │  expiration = LONG_EXPIRATION (362880000 ms)                     │
  └──────────────────────────────────────────────────────────────────┘
       │
       ▼
  Return 200: { accessToken, refreshToken, userId }
```

### Q&A

**Q: Why do we create `UsernamePasswordAuthenticationToken`? What is it?**
> Think of it as a **"login ticket"** that Spring Security understands. You can't just pass a raw email and password to Spring — you need to wrap them in this specific object. When you call `authenticationManager.authenticate(ticket)`, Spring knows how to:
> 1. Extract the email from the ticket
> 2. Call `loadUserByUsername(email)` to fetch the user from DB
> 3. Use `BCryptPasswordEncoder.matches()` to compare the raw password with the stored hash
> 4. If it matches, the ticket gets "stamped as valid" (authenticated). If not, it throws `BadCredentialsException`.
>
> **Simple analogy:** It's like filling out a login form and handing it to the security desk. They check it against their records and either let you in or reject you.

**Q: Why does `Hibernate.initialize(user.getRoles())` exist?**
> By default, Hibernate uses **Lazy Loading** for collections like `roles`. This means when you load a `User`, the `roles` field is not actually loaded from the DB — it's just a placeholder. Hibernate only goes to the DB when you actually access `user.getRoles()`.
>
> **The problem:** The `loadUserByUsername` method is `@Transactional`, meaning it opens a DB session. But once the method returns, the session closes. If any code *after* this method tries to access `getRoles()`, Hibernate panics because the session is closed — this is the famous `LazyInitializationException`.
>
> **The fix:** `Hibernate.initialize(user.getRoles())` forces Hibernate to load the roles *right now*, while the session is still open.
>
> **When to use it:** Whenever you have a Lazy-loaded relationship and you know you'll need that data after the transaction ends.

**Q: Why call both `loadUserByUsername` AND `findByEmail`? Can we combine them?**
> Yes, this is a **redundant database call**. Both methods query the DB by the same email. The reason both exist is:
> - `loadUserByUsername` returns Spring's `UserDetails` (needed for token generation)
> - `findByEmail` returns your `User` entity (needed for `userId`)
>
> **Better approach:** Make `loadUserByUsername` return your `User` entity directly (cast the result), or store the userId in a variable during `loadUserByUsername` and pass it back. This saves one DB round-trip per login.

**Q: Why pass both `UserDetails` and `userId` to `generateToken`? Can we just use `UserDetails`?**
> Spring's default `UserDetails` interface only has: `getUsername()`, `getPassword()`, `getAuthorities()`. It does **not** have `getUserId()`. So if you only passed `UserDetails`, you'd need an extra DB call inside `generateToken` to look up the userId. Passing it separately avoids that call. This is a valid design choice for performance.
>
> **Alternative:** You could use `CustomUserPrincipal` (which extends `User` and adds `userId`) as your `UserDetails` return type everywhere. Then you'd only need one parameter.

**Q: Why do we send `userId` in the response when it's already embedded in the token?**
> Convenience for the frontend. To extract `userId` from a JWT, the React app would need to:
> 1. Split the token at the dots
> 2. Base64-decode the middle part
> 3. Parse the JSON
> 4. Read `userId`
>
> By sending `userId` as a plain field in the response, React can just do `response.data.userId` — no decoding needed. It's a small optimization that makes frontend code simpler.

---

## 3. POST `/v1/refresh`

**Purpose:** Get a new access token using a valid refresh token (without re-entering credentials).

**Source Files:**
- Controller: [AuthController.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java) → [refresh](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L120-L139)
- JWT: [JwtUtil.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java) → [validateRefreshToken](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java#L94-L108) and [getAuthentication](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java#L111-L140)

### Why Do We Need This?

```
  Access Token (short life: ~100 min)     Refresh Token (long life: ~4.2 days)
  ┌──────────────────────────────┐        ┌───────────────────────────────┐
  │ Used for every API call      │        │ Used ONLY to get a new        │
  │ Sent in: Authorization header│        │ access token                  │
  │ If stolen: damage is limited │        │ Sent in: request body         │
  │ because it expires quickly   │        │ Stored more securely          │
  └──────────────────────────────┘        └───────────────────────────────┘

  When access token expires:
  ┌────────────────┐    refresh    ┌────────────────┐
  │ Frontend sees  │ ─────────►   │ /v1/refresh     │ → New access token
  │ 401 Unauthorized│              │ with refresh    │
  └────────────────┘              │ token in body   │
                                  └────────────────┘

  When refresh token ALSO expires:
  ┌────────────────┐
  │ User must      │ → Back to /v1/login with email + password
  │ login again    │
  └────────────────┘
```

### Step-by-Step Flow

```
Client sends POST /api/auth/v1/refresh with { "refreshToken": "..." }
       │
       ▼
  ┌─ Step 1: Validate Refresh Token ─────────────────────────┐
  │                                                          │
  │  jwtUtil.validateRefreshToken(refreshToken)              │
  │                                                          │
  │  This does two checks:                                   │
  │  a) Parse the JWT using the secret key.                  │
  │     If the signature doesn't match → exception → false   │
  │  b) Check the "type" claim equals "REFRESH"              │
  │     This prevents someone from using an access token     │
  │     to refresh (because access token has type="ACCESS")  │
  │  c) Check the expiration date is still in the future     │
  └──────────────────────────────────────────────────────────┘
       │ (valid)
       ▼
  ┌─ Step 2: Extract Identity from Token ──────────────┐
  │                                                    │
  │  jwtUtil.getAuthentication(refreshToken)           │
  │  → Parses the JWT claims                           │
  │  → Extracts: userId, username (subject), roles     │
  │  → Wraps them in a CustomUserPrincipal object      │
  │  → Returns it (gives us .getUsername())            │
  └────────────────────────────────────────────────────┘
       │
       ▼
  ┌─ Step 3: Load User & Generate New Token ──────────┐
  │                                                    │
  │  loadUserByUsername(username)  ← DB call 1         │
  │  findByEmail(username)        ← DB call 2         │
  │  (same redundancy as login)                        │
  │                                                    │
  │  generateToken(userDetails, userId)                │
  │  → Creates NEW access token only                   │
  │  → Refresh token stays the same (not rotated)      │
  └────────────────────────────────────────────────────┘
       │
       ▼
  Return 200: { accessToken: "new_token" }
```

### Q&A

**Q: Should the refresh token be in the request body or the Authorization header?**
> **Request body is correct** (or ideally, an `HttpOnly` cookie). The `Authorization` header is reserved for the access token. If you put the refresh token there, your JWT filter would try to validate it as an access token, fail (because `type` is `REFRESH`, not `ACCESS`), and reject the request.

**Q: What happens when the refresh token also expires?**
> The session is completely dead. The user must log in again with email + password. There is no way around this — it's by design for security. Some apps show a "Your session has expired, please log in again" message.

**Q: How do `validateToken` and `validateRefreshToken` differ? Can someone use another person's valid JWT?**
> Both methods do the same thing with one key difference:
> - `validateToken` checks `type == "ACCESS"`
> - `validateRefreshToken` checks `type == "REFRESH"`
>
> This prevents a refresh token from being used as an access token, and vice versa.
>
> **About stealing someone else's JWT:** If someone steals another user's valid JWT, they can use it — the server has no way to tell the difference because JWTs are **self-contained**. The server doesn't store tokens; it only checks the signature and expiration. **This is exactly why:**
> - Access tokens are short-lived (to limit damage)
> - You should use HTTPS (to prevent interception)
> - A token blacklist/revocation system (e.g., Redis) is the proper enterprise solution

**Q: What are "claims" in a JWT?**
> Claims are just **key-value data stored inside the JWT**. Think of a JWT as a sealed envelope. The claims are the information written on the letter inside:
> ```json
> {
>   "sub": "user@email.com",    ← "subject" claim (standard)
>   "roles": ["ROLE_BUYER"],    ← custom claim
>   "type": "ACCESS",           ← custom claim
>   "userId": 42,               ← custom claim
>   "iat": 1690000000,          ← "issued at" claim (standard)
>   "exp": 1690006000           ← "expiration" claim (standard)
> }
> ```
> The `Claims` object in Java is just a `Map` that lets you read these values using `claims.get("roles")`, `claims.getSubject()`, etc.

**Q: What is `SimpleGrantedAuthority`?**
> Spring Security has a rule: **all user permissions must be wrapped in a `GrantedAuthority` object.** You can't just pass a String like `"ROLE_BUYER"` — Spring won't understand it. `SimpleGrantedAuthority` is Spring's basic wrapper class:
> ```java
> // This won't work with Spring Security:
> String role = "ROLE_BUYER";
>
> // This is what Spring expects:
> GrantedAuthority authority = new SimpleGrantedAuthority("ROLE_BUYER");
> ```
> When we extract roles from the JWT claims, we convert each role string into a `SimpleGrantedAuthority` so Spring Security can use them for access control (`hasRole("BUYER")`).

**Q: Why put username, authorities, AND userId in `CustomUserPrincipal` if we only need the username in the controller?**
> [CustomUserPrincipal](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/dto/CustomUserPrincipal.java) is used in **many** places, not just one controller. For example:
> - **Cart controller** might need `userId` to fetch the user's cart
> - **Order controller** might need `userId` to create an order
> - **Admin endpoints** might check `authorities` to verify admin role
>
> By putting everything in one object, **any** controller can access any of this data without making a DB call. It's like carrying an ID card — you might only show your name at one checkpoint, but the card also has your photo and address ready for other checkpoints.

---

## 4. GET `/v1/oauth-success`

**Purpose:** A landing page for the React frontend to grab JWT tokens after Google OAuth login completes.

**Source File:** [AuthController.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java) → [oauthSuccess](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L148-L155)

### The Complete OAuth Flow (Big Picture)

```
  ┌──────────┐   1. Click "Login with Google"     ┌──────────────────┐
  │  React   │ ─────────────────────────────────► │  Spring Backend   │
  │ Frontend │   redirects to Google               │  /oauth2/authori- │
  │          │                                     │  zation/google    │
  └──────────┘                                     └────────┬─────────┘
                                                            │
       ┌────────────────────────────────────────────────────┘
       │ 2. Spring redirects user to Google's login page
       ▼
  ┌──────────────────┐   3. User enters Google credentials
  │  Google Login    │
  │  Page            │
  └────────┬─────────┘
           │ 4. Google sends auth code back to Spring
           ▼
  ┌──────────────────┐   5. Spring exchanges code for user info
  │  Spring Security │   6. Calls OAuthSuccessHandler
  │  (automatic)     │   7. Handler creates/finds user, generates JWTs
  └────────┬─────────┘
           │ 8. Redirects to React with tokens in URL:
           │    http://localhost:3000/oauth-success?accessToken=xxx&refreshToken=yyy
           ▼
  ┌──────────────────┐   9. React reads tokens from URL params
  │  React Frontend  │   10. Stores them in localStorage
  │  /oauth-success  │   11. User is now logged in!
  └──────────────────┘
```

### Q&A

**Q: Where do `accessToken` and `refreshToken` come from in the request parameters?**
> They **don't come from the user or Google**. Your own backend generates them in the [OAuthSuccessHandler](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/OAuthSuccessHandler.java#L61-L62) and then **redirects** the browser to `http://localhost:3000/oauth-success?accessToken=xxx&refreshToken=yyy`. So when this endpoint receives the request, the tokens are in the URL because **your own backend put them there** during the redirect.

**Q: What's the actual use of this endpoint if it just wraps the tokens in a response?**
> This endpoint exists purely as a **handover point** between your backend and React. After OAuth, the browser is redirected to this URL. React's router catches it, reads the tokens from URL parameters, saves them to `localStorage`, and then redirects the user to the dashboard. Without this endpoint, React would have no way to receive the tokens after Google login.

> [!IMPORTANT]
> **Security Note:** Passing tokens in URL parameters is visible in browser history and server logs. A more secure approach is to use `HttpOnly` cookies or a short-lived authorization code that React exchanges for tokens via a separate API call.

---

## 5. GET `/verify-email`

**Purpose:** Verify a user's email address by clicking the link sent during registration.

**Source File:** [AuthController.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java) → [verifyEmail](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L157-L176)

### Step-by-Step Flow

```
User clicks link in email:
/api/auth/verify-email?token=550e8400-e29b-41d4-a716-446655440000
       │
       ▼
  1. Look up token in VerificationToken table
     → If not found → 400: "Invalid verification token"
       │
       ▼
  2. Check if token has expired (15-minute window)
     → If expired → 400: "Token has expired"
       │
       ▼
  3. Token is valid!
     → Get the linked User (EAGER loaded, always available)
     → Set user.emailVerified = true
     → Save user to DB
       │
       ▼
  4. Delete the used token (prevents reuse)
       │
       ▼
  Return 200: "Email verified successfully! You can now log in."
```

### Additional Context

> [!TIP]
> **Where else should email verification be enforced?**
> - At time of placing an order — if the user hasn't verified their email, show a "Verify your email to continue" prompt
> - In the user profile page — show a "Verify" button next to unverified email
> - Optionally, block certain features (like adding a payment method) until email is verified

---

## 6. OAuth Success Handler

**Purpose:** Called automatically by Spring Security after a successful Google OAuth login. Creates the user (if new) and generates JWT tokens.

**Source File:** [OAuthSuccessHandler.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/OAuthSuccessHandler.java)

### Step-by-Step Flow

```
Google OAuth login successful
Spring Security automatically calls onAuthenticationSuccess(...)
       │
       ▼
  1. Extract email from Google's OAuth2User object
     (Google provides: email, name, picture, locale)
       │
       ▼
  2. Call userService.processOAuthPostLogin(email)
     ┌──────────────────────────────────────────────┐
     │  a) Check if user with this email exists      │
     │                                              │
     │  IF NOT EXISTS (first-time Google login):     │
     │  • Find or create the "BUYER" role            │
     │  • Create new User with:                      │
     │    - email from Google                        │
     │    - random UUID as mobile number             │
     │      (placeholder, since Google doesn't       │
     │       provide phone numbers)                  │
     │    - random BCrypt password                   │
     │      (user will never use it, they log in     │
     │       via Google)                             │
     │    - enabled = true                           │
     │    - role = BUYER                             │
     │  • Save to DB                                 │
     │                                              │
     │  IF EXISTS (returning Google user):            │
     │  • Just load the existing user                │
     │                                              │
     │  Hibernate.initialize(roles) to force-load    │
     │  Return Spring UserDetails with roles         │
     └──────────────────────────────────────────────┘
       │
       ▼
  3. Get userId from DB (redundant — see improvement note)
       │
       ▼
  4. Generate access + refresh tokens
       │
       ▼
  5. CLEAN UP the OAuth session:
     SecurityContextHolder.clearContext()
     session.invalidate()
     (Because we're switching to stateless JWT mode)
       │
       ▼
  6. Redirect browser to React app:
     http://localhost:3000/oauth-success?accessToken=xxx&refreshToken=yyy
```

### Q&A

**Q: How does Spring know to call this handler after Google login?**
> In [SecurityConfig.java line 113-114](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/SecurityConfig.java#L113-L114):
> ```java
> .oauth2Login(oauth2 -> oauth2.successHandler(oAuthSuccessHandler))
> ```
> This tells Spring: "After any OAuth2 login succeeds, call `oAuthSuccessHandler.onAuthenticationSuccess()`." Spring internally handles the entire Google handshake (redirect to Google → get auth code → exchange for user info) and then fires this handler.

**Q: Why use `Hibernate.initialize` here?**
> Same reason as in the login flow. The `roles` collection on the User entity is Lazy-loaded by default. After the `processOAuthPostLogin` method returns, the DB session closes. If the token generation code tries to access `roles` after that, it crashes. So we force-load roles while the session is still open.

**Q: We just saved the role, so why call the role array again?**
> When you do `user.getRoles().add(customerRole)` and then `userRepository.save(user)`, the role is saved to the **database**. But to generate a JWT token, we need the roles as a **Java String array** in memory. `Hibernate.initialize` ensures the in-memory collection is fully loaded, and then we convert it to `String[]` for the JWT `claim("roles", roles)` call.

**Q: Why call `userRepository.findByEmail(email)` again to get userId when we already have the user?**
> This is indeed **redundant**. The `processOAuthPostLogin` method already loads/creates the user. The fix is to either:
> - Return the `User` entity (not just `UserDetails`) from `processOAuthPostLogin`
> - Or note that `userRepository.save(user)` returns the saved entity with its auto-generated ID
>
> Either way, you can avoid this extra DB call.

**Q: What is `SecurityContextHolder.clearContext()` and `session.invalidate()`?**
> When Google OAuth completes, Spring creates a **server-side session** (stored in memory) to hold the OAuth authentication state. But our app uses **stateless JWTs** — we don't want sessions. If we don't clear them:
> - **Memory leak:** Each Google login creates a session object that never gets cleaned up
> - **Confusion:** Two authentication mechanisms (session + JWT) existing simultaneously can cause unexpected behavior
>
> `SecurityContextHolder.clearContext()` removes the "currently logged in" state from Spring's memory. `session.invalidate()` destroys the HTTP session on the server. After this, the user is authenticated **only** via the JWT tokens we just generated.

---

## 7. SecurityConfig — The Rulebook

**Purpose:** This is the **single most important class** for security. It defines which endpoints are public, which need authentication, which need specific roles, and what filters to apply.

**Source File:** [SecurityConfig.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/SecurityConfig.java)

### How to Read the Filter Chain

```java
http
  // 1. CSRF Protection
  .csrf(csrf -> csrf
      .ignoringRequestMatchers("/api/**")  // Disabled for our JWT APIs
  )

  // 2. CORS
  .cors(Customizer.withDefaults())  // Uses our corsConfigurationSource() bean

  // 3. Session Management
  .sessionManagement(session -> session
      .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED)
      // IF_REQUIRED = create a session only when needed (for OAuth)
      // For a purely stateless JWT app, use STATELESS
  )

  // 4. Exception Handling
  .exceptionHandling(exception -> exception
      .defaultAuthenticationEntryPointFor(
          new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED),
          request -> request.getRequestURI().startsWith("/api/")
      )
      // Without this: unauthenticated API calls redirect to a login page
      // With this: unauthenticated API calls get a clean 401 JSON response
  )

  // 5. Authorization Rules (WHO can access WHAT)
  .authorizeHttpRequests(auth -> auth
      .dispatcherTypeMatchers(FORWARD, ERROR).permitAll()
      .requestMatchers("/api/auth/v1/login", ...).permitAll()   // Public
      .requestMatchers("/api/cart/**", ...).hasAnyRole("BUYER","SELLER")
      .requestMatchers("/actuator/**").hasRole("ADMIN")
      .anyRequest().authenticated()  // Everything else needs a valid JWT
  )

  // 6. OAuth2 Login Configuration
  .oauth2Login(oauth2 -> oauth2.successHandler(oAuthSuccessHandler))

  // 7. Add our JWT filter BEFORE Spring's default filter
  .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
```

### Q&A

**Q: When is CSRF needed and when not?**
> **CSRF (Cross-Site Request Forgery)** is an attack where a malicious website tricks your browser into making requests to your app using your existing session cookies.
>
> - **Needed when:** Your app uses cookies for authentication (server-side sessions). Because browsers automatically attach cookies to every request, a malicious site can exploit this.
> - **Not needed when:** Your app uses JWTs in the `Authorization` header. A malicious site can't automatically add headers — JavaScript on a different domain can't access your JWT.
>
> Your app disables CSRF for `/api/**` (JWT-based APIs) but keeps it enabled for OAuth flows (which temporarily use cookies/sessions).

**Q: What does `dispatcherTypeMatchers(FORWARD, ERROR)` do?**
> When your application crashes and Spring tries to show an error page, it internally creates a **new request** with type `ERROR`. Similarly, when a request is forwarded internally, it has type `FORWARD`. Without `.permitAll()` for these types, Spring would try to authenticate these internal requests and potentially cause:
> - Infinite error loops (error page needs auth → fails → triggers error → needs auth → ...)
> - Internal forwards being blocked
>
> This line says: "Let Spring's internal error and forward requests pass through without authentication."

**Q: How does the OAuth URL flow work? Where are the Google URLs defined?**
> You don't define them manually — Spring Security creates them automatically based on your `application.properties`:
> ```properties
> spring.security.oauth2.client.registration.google.client-id=xxx
> spring.security.oauth2.client.registration.google.client-secret=xxx
> ```
> From this config, Spring auto-generates:
> - `/oauth2/authorization/google` → Initiates the Google login flow
> - `/login/oauth2/code/google` → Receives Google's callback
>
> The flow: User visits `/oauth2/authorization/google` → Spring redirects to Google → Google authenticates → Google redirects back to `/login/oauth2/code/google` → Spring processes it → Calls `oAuthSuccessHandler`.

**Q: Why do we need `authenticationManager` bean?**
> In newer Spring Security versions, `AuthenticationManager` is not exposed as a bean by default. But we need it in [AuthController.java line 89](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L89) to manually trigger `authenticate()`. The `@Bean` method in SecurityConfig explicitly makes it available for injection into the controller.

**Q: Why `sessionRegistry`?**
> `SessionRegistry` tracks active sessions. It's useful for features like "see all active sessions" or "limit to 1 session per user." For a purely stateless JWT app, it's **not needed** and can be removed. It's likely a leftover from when the app used session-based auth.

**Q: What is `UrlBasedCorsConfigurationSource`?**
> CORS rules need to be applied to specific URL patterns. `UrlBasedCorsConfigurationSource` is the class that **maps URL patterns to CORS configurations**:
> ```java
> source.registerCorsConfiguration("/**", configuration);
> //                                 ↑
> //    "/**" means: apply these CORS rules to ALL endpoints
> ```
> If you wanted different CORS rules for different URLs (e.g., stricter rules for `/api/admin/**`), you could register multiple configurations with different patterns.

---

## 8. JwtAuthenticationFilter — The Gatekeeper

**Purpose:** Intercepts every incoming request, checks for a JWT in the `Authorization` header, and if valid, tells Spring Security "this user is authenticated."

**Source File:** [JwtAuthenticationFilter.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtAuthenticationFilter.java)

### Step-by-Step Flow

```
Every HTTP request passes through this filter
       │
       ▼
  1. Read the "Authorization" header
     → If missing or doesn't start with "Bearer " → skip, pass to next filter
       │
       ▼
  2. Extract the token (remove "Bearer " prefix)
       │
       ▼
  3. Validate the token (jwtUtil.validateToken):
     ┌──────────────────────────────────────────────┐
     │  a) Parse JWT using secret key                │
     │     → If signature invalid → SignatureException│
     │     → If malformed → MalformedJwtException    │
     │     → If expired → ExpiredJwtException        │
     │  b) Check type == "ACCESS"                    │
     │  c) Check expiration is in the future         │
     └──────────────────────────────────────────────┘
       │
       ▼ (valid)
  4. Extract user info (jwtUtil.getAuthentication):
     → userId, username, roles from claims
     → Create CustomUserPrincipal
       │
       ▼
  5. Set authentication in SecurityContextHolder:
     SecurityContextHolder.getContext().setAuthentication(auth)

     This is the KEY step. By setting this, Spring Security now
     considers this request as "authenticated." When the request
     reaches the controller, @AuthenticationPrincipal and
     hasRole() checks will work because Spring knows WHO the user is.
       │
       ▼
  6. chain.doFilter() → pass to next filter → eventually reaches controller
```

> [!NOTE]
> This filter extends `OncePerRequestFilter` which guarantees it runs exactly once per request. Without this guarantee, internal forwards or error dispatches could cause the filter to run multiple times.

---

## 9. Consolidated Improvement Tracker

All the improvements identified across the flow, organized by priority:

### ⚡ Performance (Redundant DB Calls)

| # | Location | Issue | Fix |
|---|----------|-------|-----|
| 1 | Login flow (AuthController:92-96) | Calls both `loadUserByUsername` and `findByEmail` — 2 DB queries for same user | Cast result of `loadUserByUsername` to your User entity, or refactor to return userId alongside UserDetails |
| 2 | Refresh flow (AuthController:126-130) | Same double-call as login | Same fix. For refresh, you can even skip DB calls entirely — the refresh token already contains username, roles, and userId in its claims |
| 3 | OAuth handler (OAuthSuccessHandler:58) | Calls `userRepository.findByEmail(email)` after `processOAuthPostLogin` which already loaded/created the user | Return the `User` entity from `processOAuthPostLogin` or use the saved entity's ID directly |

### 🔒 Security (Important for Production)

| # | Feature | Why It's Needed | Implementation |
|---|---------|-----------------|----------------|
| 1 | Logout / Token Revocation | JWTs can't be "deleted" — once issued, they're valid until expiry. If a user logs out, their token still works | Implement a Redis-backed token blacklist. On logout, add the JWT's `jti` (token ID) to Redis with TTL = remaining token lifetime. On each request, check the blacklist |
| 2 | Refresh Token Rotation | If a refresh token is stolen, attacker can keep generating new access tokens forever | When issuing a new access token via `/v1/refresh`, also issue a new refresh token and invalidate the old one |
| 3 | Mobile number uniqueness check | DB constraint exists but no service-level check — results in ugly SQL exception | Add `userRepository.findByMobileNumber(mobile) != null` check in `register()` method |

### 🏗️ Feature Additions

| # | Feature | Status | Details |
|---|---------|--------|---------|
| 1 | Admin seller approval API | Needed | `PUT /api/admin/sellers/{id}/approve` — update seller status from PENDING to APPROVED |
| 2 | Multiple addresses CRUD | Needed | `POST/PUT/DELETE /api/users/{id}/addresses` — add, update, delete addresses; flag one as default |
| 3 | Global exception handler | Recommended | `@ControllerAdvice` class to catch all exceptions and return clean JSON responses instead of stack traces |
| 4 | Remove `SessionRegistry` bean | Cleanup | Not needed for stateless JWT — it's a leftover from session-based auth |

---

> [!TIP]
> **For explaining to others:** When someone asks "how does auth work in our app?", start with Section 0 (the request journey diagram). It gives the big picture. Then drill into whichever endpoint they're curious about. The visual flow diagrams in each section are designed to be drawn on a whiteboard.


---

## 10. Additional Q&A (Deep Dive)

---

### Q1: If `@Valid` validation fails, do we need to handle it or not? What is standard practice?

**Yes, we already handle it!** The standard practice is to use a `@RestControllerAdvice` (global exception handler) to catch `MethodArgumentNotValidException`. We already have this in [GlobalExceptionHandler.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/exception/GlobalExceptionHandler.java#L44-L53):

```java
@ExceptionHandler(MethodArgumentNotValidException.class)
public ResponseEntity<Map<String, String>> handleValidationExceptions(MethodArgumentNotValidException ex) {
    Map<String, String> errors = new HashMap<>();
    ex.getBindingResult().getAllErrors().forEach((error) -> {
        String fieldName = ((FieldError) error).getField();
        String errorMessage = error.getDefaultMessage();
        errors.put(fieldName, errorMessage);
    });
    return new ResponseEntity<>(errors, HttpStatus.BAD_REQUEST);
}
```

**What happens step by step:**
1. Client sends invalid data (e.g., email = "not-an-email")
2. `@Valid` checks all annotations → finds violations
3. Spring throws `MethodArgumentNotValidException`
4. Our `GlobalExceptionHandler` catches it
5. It builds a nice map like `{ "email": "Invalid email format", "password": "Password is required" }`
6. Returns `400 Bad Request` with that map

**Without this handler,** the user would see a raw 500 error with a Java stack trace. **With it,** they see a clean field-by-field error list.

---

### Q2: What are the advantages and disadvantages of RateLimiter? What steps to add it? Any pending in our app?

**Advantages:**
| Advantage | Explanation |
|-----------|-------------|
| Prevents brute-force attacks | Someone can't try 10,000 passwords in a minute |
| Protects server resources | Stops one user from overloading the API |
| Fair usage | Ensures all users get equal access |
| Simple to add | Just an annotation + config — no code changes to business logic |

**Disadvantages:**
| Disadvantage | Explanation |
|--------------|-------------|
| Legitimate users can be blocked | If someone refreshes a page too quickly, they get 429 |
| Per-instance only | If you run 3 servers, each has its own counter (use Redis for distributed rate limiting) |*Pending for multiple server*
| No user-level granularity | Our current setup applies the same limit to ALL users combined, not per-user |

**Steps to add RateLimiter to any new endpoint:**

```
Step 1: Add Resilience4j dependency (already done in pom.xml)

Step 2: Configure in application.properties:
   resilience4j.ratelimiter.instances.<name>.limitForPeriod=5       ← max 5 calls
   resilience4j.ratelimiter.instances.<name>.limitRefreshPeriod=1m  ← per 1 minute
   resilience4j.ratelimiter.instances.<name>.timeoutDuration=0s     ← don't wait, reject immediately

Step 3: Add annotation to controller method:
   @RateLimiter(name = "<name>", fallbackMethod = "<fallbackMethodName>")

Step 4: Create fallback method (must have same params + RequestNotPermitted):
   public ResponseEntity<?> fallbackMethodName(OriginalRequest request, RequestNotPermitted ex) {
       return ResponseEntity.status(429).body("Too Many Requests");
   }
```

**Current config** (from [application.properties](file:///c:/E_Commerce/ecommerce-backend/src/main/resources/application.properties)):
- `limitForPeriod=5` → max 5 requests
- `limitRefreshPeriod=1m` → per minute
- `timeoutDuration=0s` → reject immediately if limit exceeded (don't queue)

**Where we currently use it:** Only on `/v1/register` and `/v1/login`.

**What's pending:**
| Endpoint | Needs RateLimiter? | Why |
|----------|--------------------|-----|
| `/v1/refresh` | ✅ Yes | Prevents token farming — someone could generate thousands of access tokens |
| `/verify-email` | ✅ Yes | Prevents brute-force guessing of verification tokens |
| `/v1/sellerRegister` | ✅ Yes | Same risk as buyer registration |
| `/v1/oauth-success` | ❌ No | It's called by the redirect, not directly by users |

---

### Q3: Eager vs Lazy — where is lazy used in our app? Give an example with Hibernate.initialize.

**In our [User.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/entity/User.java):**

```java
// LAZY by default (because @ManyToMany defaults to LAZY)
@ManyToMany
@JoinTable(name = "users_roles", ...)
private Set<Role> roles = new HashSet<>();    // ← LAZY

// LAZY by default (because @OneToMany defaults to LAZY)
@OneToMany(mappedBy = "user", cascade = CascadeType.ALL)
private List<Address> address;                // ← LAZY
```

**In our [VerificationToken.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/VerificationToken.java):**

```java
// EAGER because we explicitly set it
@OneToOne(targetEntity = User.class, fetch = FetchType.EAGER)
private User user;                            // ← EAGER
```

**Why the difference?**

| Relationship | Default | In Our App | Why |
|-------------|---------|------------|-----|
| `@OneToOne` | EAGER | EAGER (explicit) | Every time we load a token, we ALWAYS need the user |
| `@OneToMany` (Address) | LAZY | LAZY (default) | We DON'T always need addresses when loading a user |
| `@ManyToMany` (Roles) | LAZY | LAZY (default) | We DON'T always need roles when loading a user |

**The connection to `Hibernate.initialize`:**

Because `roles` is LAZY, when `loadUserByUsername` loads a User, the `roles` field is just a **proxy (empty placeholder)**. We must call `Hibernate.initialize(user.getRoles())` to fill it before the DB session closes.

If `roles` were EAGER (like User in VerificationToken), we would **NOT** need `Hibernate.initialize` — Hibernate would load them automatically in the same query.

**Concrete example of where LAZY causes problems:**
```java
// loadUserByUsername is @Transactional (session open)
public UserDetails loadUserByUsername(String email) {
    User user = userRepository.findByEmail(email);      // Session is OPEN
    Hibernate.initialize(user.getRoles());               // Force-load roles NOW
    // ... build UserDetails with roles
    return userDetails;
}   // Session CLOSES here

// In controller (session is ALREADY CLOSED):
UserDetails userDetails = userService.loadUserByUsername(email);
// If we hadn't initialized roles, accessing them HERE would crash:
// LazyInitializationException: could not initialize proxy - no Session
```

**If we made roles EAGER, we could remove `Hibernate.initialize`:**
```java
@ManyToMany(fetch = FetchType.EAGER)   // ← Change this
private Set<Role> roles = new HashSet<>();
```
But this is **NOT recommended** because it loads roles EVERY time a User is loaded, even when roles aren't needed (e.g., when just checking if email exists). LAZY + selective `Hibernate.initialize` is the better practice.

---
<!-- 
### Q4: If `authenticationManager.authenticate` already calls `loadUserByUsername`, why do we call it again on line 92?

**Good catch — this is indeed a redundant DB call.** Here's what happens:

```
Line 89: authenticationManager.authenticate(...)
           ↓ internally calls
         loadUserByUsername(email)    ← DB call #1 (fetches user + roles)
           ↓ checks password
           ↓ returns Authentication object

Line 92: userService.loadUserByUsername(email)  ← DB call #2 (same user again!)
```

The `Authentication` object returned by `authenticate()` on line 89 already contains a `UserDetails` inside it. You can extract it:

```java
// CURRENT (2 DB calls):
Authentication authentication = authenticationManager.authenticate(...);
UserDetails userDetails = userService.loadUserByUsername(request.getEmail());  // redundant!

// BETTER (1 DB call):
Authentication authentication = authenticationManager.authenticate(...);
UserDetails userDetails = (UserDetails) authentication.getPrincipal();  // already loaded!
```

`authentication.getPrincipal()` returns the same `UserDetails` object that `loadUserByUsername` built during `authenticate()`. So you save one DB call. -->

---

### Q5: Why force-load roles? If we use EAGER, why doesn't it load automatically?

**Important clarification: In our app, `roles` is NOT eager — it's LAZY (the default for `@ManyToMany`).**

Look at [User.java line 62-64](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/entity/User.java#L62-L64):
```java
@ManyToMany                           // ← No fetch = FetchType.EAGER here!
@JoinTable(name = "users_roles", ...)
private Set<Role> roles = new HashSet<>();
```

Since there's no `fetch = FetchType.EAGER`, Hibernate uses the default for `@ManyToMany` which is **LAZY**. That's exactly why we need `Hibernate.initialize(user.getRoles())`.

The only EAGER relationship in our app is in `VerificationToken → User` where we explicitly wrote `fetch = FetchType.EAGER`.

**Simple rule to remember:**
| Annotation | Default Fetch Type |
|-----------|-------------------|
| `@OneToOne` | EAGER |
| `@ManyToOne` | EAGER |
| `@OneToMany` | LAZY |
| `@ManyToMany` | LAZY |

---

<!-- ### Q6: How to remove the redundant `findByEmail` call? (Login, Refresh, and OAuth)

**The problem in all three places:** We call `loadUserByUsername(email)` to get `UserDetails`, and then call `findByEmail(email)` to get the `userId`. That's 2 DB calls for the same user.

#### Option A: Change return type of `loadUserByUsername` (Recommended)

Add a new method in UserService that returns the full `User` entity:

```java
// In UserService — add a new method:
@Transactional
public User loadUserEntity(String email) {
    User user = userRepository.findByEmail(email);
    if (user == null) throw new UsernameNotFoundException("User not found");
    Hibernate.initialize(user.getRoles());
    return user;  // Return the FULL entity
}
```

Then in the controller:
```java
// Login controller — BEFORE (3 DB calls):
authenticationManager.authenticate(...);                        // DB call 1
UserDetails userDetails = userService.loadUserByUsername(email); // DB call 2
User user = userService.findByEmail(email);                     // DB call 3
Long userId = user.getId();

// Login controller — AFTER (1 DB call):
Authentication auth = authenticationManager.authenticate(...);  // DB call 1 (has UserDetails)
UserDetails userDetails = (UserDetails) auth.getPrincipal();    // from memory — no DB call!
User user = userService.findByEmail(email);                     // DB call 2 (only for userId)
Long userId = user.getId();

// Even better — use getPrincipal() + loadUserEntity (1 DB call total):
Authentication auth = authenticationManager.authenticate(...);  // DB call 1
UserDetails userDetails = (UserDetails) auth.getPrincipal();    // from memory
// To get userId, either:
// a) Make loadUserByUsername return User entity and extract ID there
// b) Or keep one findByEmail call (acceptable trade-off)
```

#### Option B: Store userId in a variable during `loadUserByUsername` (Quick fix)

```java
// In UserService:
private final Map<String, Long> emailToIdCache = new ConcurrentHashMap<>();

public UserDetails loadUserByUsername(String email) {
    User user = userRepository.findByEmail(email);
    emailToIdCache.put(email, user.getId());  // cache the ID
    // ... rest same
}

public Long getUserIdByEmail(String email) {
    return emailToIdCache.get(email);  // no DB call!
}
```

#### Fix for `/v1/refresh` (0 DB calls possible):

The refresh token already contains `userId` in its claims! You don't need ANY DB call:

```java
// CURRENT (2 DB calls):
String username = jwtUtil.getAuthentication(refreshToken).getUsername();
UserDetails userDetails = userService.loadUserByUsername(username);  // DB call 1
User user = userService.findByEmail(username);                       // DB call 2
Long userId = user.getId();

// BETTER (0 DB calls):
CustomUserPrincipal principal = jwtUtil.getAuthentication(refreshToken);
String username = principal.getUsername();
Long userId = principal.getUserId();    // Already extracted from token claims!
// Use principal directly as UserDetails for token generation
String newAccessToken = jwtUtil.generateToken(principal, userId);
```

This works because `getAuthentication()` already extracts `userId`, `username`, and `roles` from the token claims and builds a `CustomUserPrincipal`. Since `CustomUserPrincipal extends User` (Spring's User), it IS a `UserDetails`.

#### Fix for OAuth handler:

```java
// CURRENT:
UserDetails userDetails = userService.processOAuthPostLogin(email);
User user = userRepository.findByEmail(email);  // redundant DB call!
Long userId = user.getId();

// BETTER — change processOAuthPostLogin to return User:
// In UserService:
@Transactional
public User processOAuthPostLoginAndReturnUser(String email) {
    User user = userRepository.findByEmail(email);
    if (user == null) {
        // ... create new user ...
        user = userRepository.save(user);  // save() returns entity with ID!
    }
    Hibernate.initialize(user.getRoles());
    return user;  // Return User entity directly
}

// In OAuthSuccessHandler:
User user = userService.processOAuthPostLoginAndReturnUser(email);
Long userId = user.getId();  // No extra DB call!
// Build UserDetails from user for token generation
``` -->

---

### Q7: Is `authenticationManager.authenticate` in AuthController related to the `authenticationManager` bean in SecurityConfig?

**Yes, they are the EXACT same object.** Here's the connection:

```
┌─ SecurityConfig.java ────────────────────────────────────────────┐
│                                                                  │
│  @Bean                                                           │
│  public AuthenticationManager authenticationManager(             │
│      AuthenticationConfiguration config) {                       │
│      return config.getAuthenticationManager();                   │
│  }                                                               │
│  ↑                                                               │
│  This creates the AuthenticationManager and registers it         │
│  as a Spring Bean (available for injection anywhere)             │
└──────────────────────────────────────────────────────────────────┘
              │
              │ Spring injects this SAME object
              ▼
┌─ AuthController.java ────────────────────────────────────────────┐
│                                                                  │
│  private final AuthenticationManager authenticationManager;      │
│                                                                  │
│  // Constructor injection — Spring provides the bean:            │
│  public AuthController(AuthenticationManager authMgr, ...) {     │
│      this.authenticationManager = authMgr;                       │
│  }                                                               │
│                                                                  │
│  // Used in login:                                               │
│  authenticationManager.authenticate(                             │
│      new UsernamePasswordAuthenticationToken(email, password)    │
│  );                                                              │
└──────────────────────────────────────────────────────────────────┘
```

**Why is the `@Bean` needed?** In older Spring Security, `AuthenticationManager` was automatically available. In newer versions, you must explicitly expose it as a `@Bean`. Without the bean in SecurityConfig, the controller's constructor would fail with: `No qualifying bean of type 'AuthenticationManager' available`.

---

<!-- ### Q8: Did we handle `BadCredentialsException`?

**Yes, in TWO places:**

1. **Locally in AuthController** ([line 113](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/auth/controller/AuthController.java#L113)):
   ```java
   catch (BadCredentialsException e) {
       return ResponseEntity.status(401).body("Invalid email or password");
   }
   ```

2. **Globally in GlobalExceptionHandler** ([line 64](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/exception/GlobalExceptionHandler.java#L64-L71)):
   ```java
   @ExceptionHandler(BadCredentialsException.class)
   public ResponseEntity<ErrorResponse> handleBadCredentials(BadCredentialsException ex) {
       return new ResponseEntity<>(new ErrorResponse("Invalid username or password", 401, ...), UNAUTHORIZED);
   }
   ```

**Note:** The local catch in AuthController will execute **first** (because it's a direct try-catch). The global handler is a safety net for any `BadCredentialsException` thrown from **other** endpoints that don't have their own try-catch. -->

---

### Q9: About `Hibernate.initialize` — is it ONLY because roles are needed in the controller after the transaction closes?

**Yes, that's exactly right.** Here's the timeline:

```
┌─ loadUserByUsername() ─────────────── @Transactional ────────────┐
│ DB Session: OPEN                                                 │
│                                                                  │
│ User user = userRepository.findByEmail(email);                   │
│ // user.roles is a LAZY proxy (placeholder, NOT loaded yet)      │
│                                                                  │
│ Hibernate.initialize(user.getRoles());                           │
│ // NOW roles are actually loaded from DB into memory             │
│                                                                  │
│ String[] rolesArray = user.getRoles().stream()...                │
│ // Works fine because roles are in memory                        │
│                                                                  │
│ return UserDetails with roles;                                   │
└──────────────────────────────────────────────────────────────────┘
  │ ← Transaction ends, DB Session CLOSES here
  ▼
┌─ AuthController (no @Transactional) ─────────────────────────────┐
│ DB Session: CLOSED                                               │
│                                                                  │
│ UserDetails userDetails = ...;                                   │
│ // userDetails.getAuthorities() works because roles were         │
│ // already converted to strings INSIDE the @Transactional method │
└──────────────────────────────────────────────────────────────────┘
```

In our specific case, the `.stream()` call happens INSIDE the `@Transactional` method, so it would actually work even without `Hibernate.initialize`. But `Hibernate.initialize` is a **safety measure** — it guarantees the collection is fully loaded, even if the code is refactored later or Spring decides to close the session early.

**Bottom line:** It's defensive programming. Better safe than `LazyInitializationException` in production.

---

### Q10: JWT secret key — it's in `.env` and it's random, right?

**Yes.** The secret key is defined in your properties/`.env` file:
```properties
jwt.secret=<your-random-key>
```

And injected via `@Value("${jwt.secret}")` in [JwtUtil.java line 32-33](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/JwtUtil.java#L32-L33).

**How JWT signature verification works:**
```
When CREATING a token:
  payload + YOUR_SECRET_KEY → HMAC-SHA256 → signature
  Token = header.payload.signature

When VALIDATING a token:
  Take the header.payload from the received token
  + YOUR_SECRET_KEY → HMAC-SHA256 → recalculated_signature
  Compare: recalculated_signature == received_signature?
  If YES → token is genuine (nobody tampered with it)
  If NO  → token was modified or signed with a different key → REJECT
```

**Why a random key matters:** If someone knows your secret key, they can create valid JWTs for any user. That's why:
- It should be long and random (at least 256 bits / 32 characters for HS256)
- It should NEVER be in your source code or Git
- It should be in `.env` or a secret manager (AWS Secrets Manager, etc.)

---

### Q11: How does HTTPS prevent token interception? How to implement Redis token blacklist?

**HTTPS (TLS encryption):**
```
Without HTTPS:
Client ──── "Bearer eyJhbGciOi..." ────► Server
               ↑
         Attacker can READ this
         (man-in-the-middle attack)

With HTTPS:
Client ──── 🔒 encrypted gibberish 🔒 ────► Server
               ↑
         Attacker sees only random bytes
         Cannot read the JWT token
```

HTTPS wraps the entire HTTP request (headers, body, URL path) in TLS encryption. Even if someone intercepts the network traffic, they see encrypted data — not your JWT.

**Redis Token Blacklist — How to implement:** **pending**

```
Step 1: Add a unique ID (jti) to every token:
  .claim("jti", UUID.randomUUID().toString())  // in generateToken()

Step 2: On LOGOUT → add the jti to Redis:
  // POST /v1/logout
  String jti = extractJtiFromToken(token);
  long remainingTTL = token.expiration - now;     // don't keep forever
  redisTemplate.opsForValue().set(
      "blacklist:" + jti, "revoked", remainingTTL, TimeUnit.MILLISECONDS
  );

Step 3: On EVERY REQUEST → check Redis in JwtAuthenticationFilter:
  String jti = claims.get("jti", String.class);
  if (redisTemplate.hasKey("blacklist:" + jti)) {
      response.setStatus(401);
      response.getWriter().write("Token has been revoked");
      return;  // block the request
  }

Step 4: Redis entries auto-expire (TTL) so old blacklist entries
  are automatically cleaned up when the token would have expired anyway.
```

---

### Q12: Can we just use a `Map` instead of `Claims`? What's the difference?

**`Claims` IS a `Map`.** It extends `java.util.Map<String, Object>`. So you CAN use all Map methods on it:

```java
Claims claims = Jwts.parserBuilder()...parseClaimsJws(token).getBody();

// Map methods work:
claims.get("roles");              // ← Map method
claims.get("userId");             // ← Map method

// But Claims also adds JWT-specific convenience methods:
claims.getSubject();              // ← same as claims.get("sub")
claims.getExpiration();           // ← same as claims.get("exp") but returns Date
claims.getIssuedAt();             // ← same as claims.get("iat") but returns Date
claims.get("userId", Long.class); // ← type-safe get (auto-casts to Long)
```

**So the difference is just convenience.** `Claims` gives you helper methods for standard JWT fields (`sub`, `exp`, `iat`) and type-safe getters. Using a raw `Map<String, Object>` would work but you'd need manual casting everywhere.

---

### Q13: Can we change the `/oauth2/authorization/google` URL? After Google returns, what calls what?

**Can we change it?** Partially. The base path `/oauth2/authorization/` is hardcoded by Spring Security. The `google` part comes from your `application.properties`:
```properties
spring.security.oauth2.client.registration.google.client-id=xxx
```
The word after `registration.` (in this case `google`) becomes the URL suffix. If you named it `myapp`, the URL would be `/oauth2/authorization/myapp`.

**The complete flow after Google responds:**
```
1. User visits /oauth2/authorization/google
      ↓
2. Spring redirects to Google login page
      ↓
3. User logs in at Google
      ↓
4. Google redirects back to: /login/oauth2/code/google?code=xxx
   (Spring auto-creates this callback URL)
      ↓
5. Spring's OAuth2LoginAuthenticationFilter intercepts this
      ↓
6. Spring exchanges the code for Google's access token
      ↓
7. Spring uses Google's access token to fetch user info (email, name)
      ↓
8. Spring creates an Authentication object with OAuth2User
      ↓
9. Spring calls our OAuthSuccessHandler.onAuthenticationSuccess()
      ↓
10. Our handler creates/finds user, generates JWT tokens
      ↓
11. Our handler redirects to React: /oauth-success?accessToken=xxx
```

Steps 4-8 are **completely handled by Spring** — you don't write any code for them.

---

### Q14: From where do the tokens get added to the request parameters of `/v1/oauth-success`?

Look at [OAuthSuccessHandler.java line 71](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/OAuthSuccessHandler.java#L71):

```java
response.sendRedirect(redirectUrl + accessToken + "&refreshToken=" + refreshToken);
```

The `redirectUrl` is loaded from `application.properties`:
```properties
app.oauth2.redirect-uri=http://localhost:3000/oauth-success
```

So the final redirect URL becomes:
```
http://localhost:3000/oauth-success
```

When the browser follows this redirect, React's router picks up the URL, reads `accessToken` and `refreshToken` from the query parameters using `URLSearchParams`, and saves them to `localStorage`.

**Key point:** The `/v1/oauth-success` endpoint in AuthController is a **separate backend endpoint**. The OAuth handler redirects to the **React frontend URL**, not to this backend endpoint. The backend endpoint exists for API-style token handoff if needed.

---

### Q15: If we send access and refresh tokens together, can someone who knows one get the other?

**No, knowing the access token does NOT reveal the refresh token.** They are two completely separate JWT strings with different content and signatures. You can't derive one from the other.

**But the concern about the RESPONSE is valid.** If someone intercepts the HTTP response (man-in-the-middle), they see BOTH tokens. Solutions:

| Approach | How It Works | Security Level |
|----------|-------------|----------------|
| **HTTPS** (minimum) | Encrypts the entire response — attacker can't read either token | Good |
| **HttpOnly Cookie for refresh token** | Refresh token is stored in a cookie that JavaScript can't access | Better |
| **Separate responses** | Access token in response body, refresh token in HttpOnly cookie | Best |

**Recommended approach:** **pending**
```java
// In login endpoint:
ResponseCookie refreshCookie = ResponseCookie.from("refreshToken", refreshToken)
    .httpOnly(true)      // JavaScript can't access it (prevents XSS theft)
    .secure(true)         // Only sent over HTTPS
    .path("/api/auth")    // Only sent to auth endpoints
    .maxAge(Duration.ofDays(7))
    .sameSite("Strict")   // Prevents CSRF
    .build();
response.addHeader("Set-Cookie", refreshCookie.toString());

// Response body only has access token:
return ResponseEntity.ok(new AuthenticationResponse(accessToken, null, userId));
```

---

### Q16: Explanation of lines 568-570 ("We saved role, why call role array again?")

This is about the OAuth flow in `processOAuthPostLogin`. Here's what happens step by step:

```java
// Step 1: We create the role and save it to DB
Role customerRole = new Role();
customerRole.setRoleName("BUYER");
roleRepository.save(customerRole);      // Saved to DATABASE ✅

// Step 2: We add the role to the user object and save user
user.getRoles().add(customerRole);       // Added to USER OBJECT in Java memory ✅
userRepository.save(user);               // Saved relationship to DATABASE ✅

// Step 3: Why Hibernate.initialize again?
Hibernate.initialize(user.getRoles());
```

**Answer:** After `userRepository.save(user)`, Hibernate might replace the `roles` collection with a **new proxy object** (managed by Hibernate's internal tracking). This new proxy might not be initialized. `Hibernate.initialize` ensures the collection is definitely loaded and not a stale proxy.

For a **new user** (just created), this is mostly a safety measure. But for a **returning user** (already exists in DB), their roles haven't been loaded yet — so `Hibernate.initialize` is essential.

```java
// Step 4: Convert DB entities to String array for JWT
String[] rolesArray = user.getRoles().stream()
    .map(role -> role.getRoleName())     // Need actual Role objects, not proxies
    .toArray(String[]::new);
```

**In simple words:** The DB stores the **relationship** (user_id ↔ role_id). The JWT needs **role name strings** like `["ROLE_BUYER"]`. We "call the role array again" because we're converting from database entities to plain text for the token.

---

### Q17: OAuth and SecurityContextHolder — does the user need to login again after closing the browser?

**It depends on where React stores the tokens, not on SecurityContextHolder.** Here's why:

```
OAuth Login Flow:
1. Google authenticates → Spring creates a SERVER SESSION
2. OAuthSuccessHandler generates JWT tokens
3. OAuthSuccessHandler CLEARS the session (SecurityContextHolder.clearContext())
4. Tokens are sent to React via URL redirect
5. React saves tokens to storage

After browser close:
- localStorage PERSISTS → tokens survive browser close → user stays logged in ✅
- sessionStorage CLEARED → tokens lost → user must login again ❌
- In-memory variable CLEARED → tokens lost on page refresh → must login again ❌
```

**The `SecurityContextHolder.clearContext()` does NOT cause re-login.** It only clears the **server-side** OAuth session (which we don't need anymore because we switched to JWTs). The JWTs stored in the browser are completely independent of the server session.

**User needs to re-login only when:**
- Access token expires AND refresh token also expires
- User explicitly logs out (and tokens are deleted from browser)
- Tokens are manually deleted from browser storage

---

### Q18: CSRF is disabled for JWT, but we also use OAuth — is that a problem?

**No, it's not a problem because of how our SecurityConfig handles it:**

```java
.csrf(csrf -> csrf
    .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
    .ignoringRequestMatchers("/api/**", "/swagger-ui/**", "/v3/api-docs/**")
)
```

**What this means:**
- CSRF is **enabled** for all routes by default (including OAuth routes)
- CSRF is **disabled only** for `/api/**` routes (our JWT-based REST APIs)

OAuth routes like `/oauth2/authorization/google` and `/login/oauth2/code/google` do NOT match `/api/**`, so they **still have CSRF protection**. This is correct because:
- OAuth flow uses server sessions (stateful) → needs CSRF protection ✅
- Our REST APIs use JWT headers (stateless) → don't need CSRF protection ✅

---

### Q19: What does "Let Spring's internal error and forward requests pass through" mean?

When your app crashes (e.g., NullPointerException in a controller), Spring internally creates a **new request** to the `/error` endpoint to show an error page. This internal request has `DispatcherType.ERROR`.

```
Without .dispatcherTypeMatchers(ERROR, FORWARD).permitAll():

  Original request: GET /api/cart/items
    → Controller throws NullPointerException
    → Spring creates INTERNAL request to /error (type = ERROR)
    → Spring checks "does this ERROR request have a JWT?"
    → It doesn't (it's internal) → Spring returns 401
    → User sees "Unauthorized" instead of the actual error message! ❌

With .dispatcherTypeMatchers(ERROR, FORWARD).permitAll():

  Original request: GET /api/cart/items
    → Controller throws NullPointerException
    → Spring creates INTERNAL request to /error (type = ERROR)
    → Spring allows it through without auth check
    → User sees the actual error message ✅
```

**FORWARD** is similar — when one servlet forwards to another internally (e.g., Spring MVC forwarding to a view), it shouldn't need a JWT.

---

### Q20: We use both OAuth and JWT — do we need `SessionRegistry`?

**For your current setup: No, you can safely remove it.**

`SessionRegistry` is used for:
1. Tracking all active sessions (e.g., "show me all logged-in users")
2. Limiting concurrent sessions (e.g., "only 1 session per user")

But in our app:
- OAuth sessions are **temporary** — we create them during Google login and immediately destroy them in `OAuthSuccessHandler`
- After that, everything is JWT-based (no sessions)
- We don't have any feature that needs to track or limit sessions

The `SessionRegistry` bean in SecurityConfig is a leftover and can be removed.

> [!NOTE] **pending**
> If you later add a feature like "log out from all devices" or "see all active sessions," you'd use the **Redis token blacklist** (from Q11) instead of `SessionRegistry`, because your auth is JWT-based.

---

## 11. Pending Action Items

| # | Task | Priority | Details |
|---|------|----------|---------|
<!-- | 1 | Logout & Redis Token Blacklist | 🔴 High | Add `/api/auth/v1/logout` endpoint. Store revoked JWT `jti` in Redis with remaining TTL to invalidate tokens immediately on logout. |
| 2 | Service-level Mobile Uniqueness Check | 🔴 High | Add explicit `userRepository.findByMobileNumber(mobile)` check in `UserService.register()` to return a clean 400 error instead of a raw SQL constraint exception. | -->
<!-- | 3 | OAuth: HttpOnly Cookies instead of URL params | 🟡 Medium | Passing JWTs in URL query params exposes them in browser history/server logs. Transition to `ResponseCookie` with `httpOnly(true).secure(true)`. | -->
<!-- | 4 | Email Verification Enforcement | 🟡 Medium | Enforce `emailVerified == true` before allowing users to place orders (`/api/order/**`). Show "Resend Verification" in profile and checkout. | -->
<!-- | 5 | Refresh Token Rotation | 🟡 Medium | When `/v1/refresh` is called, generate both a NEW Access Token AND a NEW Refresh Token, invalidating the old refresh token. | -->
<!-- | 6 | Expand Rate Limiting | 🟡 Medium | Add Resilience4j `@RateLimiter` to `/v1/refresh`, `/verify-email`, and `/v1/sellerRegister` to prevent abuse. | -->
<!-- | 7 | Clean up `SessionRegistry` Bean | 🔵 Low | Remove unused `SessionRegistry` bean from [SecurityConfig.java](file:///c:/E_Commerce/ecommerce-backend/src/main/java/com/ecommerce/demo/config/SecurityConfig.java) (unnecessary for stateless JWT auth). | -->
| 8 | Mobile OTP-based Login | 🟢 Future | Add `/v1/send-otp` and `/v1/verify-otp` endpoints using Twilio/MSG91 with Redis TTL storage. |
| 9 | Forgot Password / Password Reset Flow (/v1/forgot-password & /v1/reset-password via Email reset token). | 🟢 Future | 

---

## 12. Redis Token Blacklist & Logout Flow — Deep Dive

---

### 12.1 Token Validation in `/v1/logout`

When a client calls `/v1/logout`, they pass the JWT access token in the `Authorization` header:

```java
String authHeader = request.getHeader("Authorization");

// Check 1: Is header present and formatted correctly?
if (authHeader == null || !authHeader.startsWith("Bearer ")) {
    return ResponseEntity.badRequest().body("Missing Authorization Header");
}

// Check 2: Strip off "Bearer " (7 characters) to get raw JWT
String token = authHeader.substring(7);
```

If missing or malformed, the API immediately returns `400 Bad Request`.

---

### 12.2 Claims Parsing & Helper Methods in `JwtUtil`

`getClaims(token)` parses the JWT signature using `secretKey` and returns the payload (`Claims` object):

```java
public Claims getClaims(String token) {
    return Jwts.parserBuilder()
            .setSigningKey(Keys.hmacShaKeyFor(secretKey.getBytes(StandardCharsets.UTF_8)))
            .build()
            .parseClaimsJws(token)
            .getBody();
}

public String getJtiFromToken(String token) {
    return getClaims(token).getId(); // Extract unique JTI claim
}

public Date getExpirationFromToken(String token) {
    return getClaims(token).getExpiration(); // Extract exp claim
}
```

> 💡 **Optimization:** In `AuthController`, call `jwtUtil.getClaims(token)` once directly to avoid parsing the JWT twice:
> ```java
> Claims claims = jwtUtil.getClaims(token);
> String jti = claims.getId();
> Date expiration = claims.getExpiration();
> ```

---

### 12.3 TTL Calculation & Units (Milliseconds vs. Microseconds)

```java
long remainingTimeMs = expiration.getTime() - System.currentTimeMillis();
```

#### Why calculate remaining time (`remainingTimeMs`)?
- Suppose a token expires at 12:10 PM, and the user logs out at 12:00 PM.
- Remaining lifespan = **10 minutes** (600,000 ms).
- We instruct Redis: *"Hold this token ID in the blacklist for 10 minutes, then auto-delete it."*
- After 12:10 PM passes, the token naturally expires on its own, and Redis auto-deletes the key to prevent memory leaks.

#### Why `if (timeToLiveMs > 0)`?
If a token has **already expired**, `expiration.getTime() - System.currentTimeMillis()` returns a negative number. Storing already-expired tokens in Redis is unnecessary because `jwtUtil.validateToken()` will reject them anyway.

#### Why Milliseconds vs. Microseconds?
- `1 Second = 1,000 Milliseconds = 1,000,000 Microseconds`.
- `System.currentTimeMillis()` returns time in **Milliseconds**.
- **If set to `TimeUnit.MICROSECONDS`:** Redis converts 600,000 to **0.6 seconds**! After 0.6 seconds, Redis deletes the key, and the token is un-blacklisted! ❌
- **If set to `TimeUnit.MILLISECONDS`:** Redis holds the key for 600,000 ms = **10 minutes**. Exact remaining token life! ✅

---

### 12.4 Spring Redis Management & Filter Verification

#### How Spring manages Redis:
Spring Data Redis connects to Redis (port 6379). `StringRedisTemplate` operates key-value storage:

```
Redis Key-Value Storage:
Key                    Value      TTL
------------------------------------------------
"blacklist:uuid-1234"  "revoked"  10 minutes
"blacklist:uuid-5678"  "revoked"  2 minutes
```

Method call:
```java
redisTemplate.opsForValue().set("blacklist:" + jti, "revoked", timeToLiveMs, TimeUnit.MILLISECONDS);
```
Sends Redis command: `SETEX blacklist:uuid-1234 600 "revoked"`.

#### How `JwtAuthenticationFilter` checks Redis:
On **every incoming request**:

```java
if (jwtUtil.validateToken(token)) {
    String jti = jwtUtil.getJtiFromToken(token);

    // Ask Redis: "Is key 'blacklist:<jti>' present?"
    if (tokenService.isBlacklisted(jti)) {
        log.warn("Attempt to use blacklisted token: {}", jti);
        
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.getWriter().write("{\"error\":\"Token is blacklisted\"}");
        return; // Stop filter chain immediately!
    }

    // If NOT blacklisted -> Continue authentication & pass to Controller
    SecurityContextHolder.getContext().setAuthentication(auth);
}
```

---

### 12.5 Optional Production Enhancements

1. **Blacklisting Refresh Tokens on Logout:**
   Accept `refreshToken` in `/v1/logout` payload and blacklist its `jti` alongside the access token.
2. **Cookie Revocation:**
   If storing refresh tokens in `HttpOnly` cookies, set `maxAge(0)` on logout to clear the cookie from the browser.