# Authentication Request Flow Visualization

This document displays the visual systems flow chart for the request lifecycles inside the Spring Boot/Spring Security authentication module.

## Request Flow Diagram

![Authentication Request Flow Diagram](file:///c:/E_Commerce/ecommerce-backend/Documents/flow%20png/auth_request_flows.png)

---

## Explanation of Key Flow Paths Shown

### 1. Manual User Registration Flow
* **Client Request:** Calls `POST /api/auth/v1/register` with email, password, mobile, and address JSON parameters.
* **Controller Hook:** `AuthController.registerUser` maps validation and coordinates execution.
* **Service Evaluation:** `UserService.register` checks if the email already exists in the database.
* **Hashed Persistence:** Passwords are cryptographically encoded using `BCrypt` and stored alongside address entities.
* **Email Verification:** Automatically generates a UUID confirmation token in database and triggers email dispatch.

### 2. Manual Login Flow
* **Client Request:** Calls `POST /api/auth/v1/login` with email and password.
* **Authentication Validation:** Injected `AuthenticationManager` performs security provider evaluation checks.
* **DB Loading:** Service resolves database hashed records using `loadUserByUsername`.
* **Token Generation:** `JwtUtil` constructs Access and Refresh tokens containing User ID and Role claims.
* **Response Return:** Sends HTTP 200 OK with `AuthenticationResponse` DTO containing tokens and User ID.

### 3. Secured Endpoint JWT Interception (Starts at Filter)
* **Starts at Filter:** This flow starts directly at **`JwtAuthenticationFilter.doFilterInternal()`**. 
* **Why?** Secure endpoints (like `/api/cart/v1/addToCart`) do not have an API call dedicated to checking the token. Instead, Spring Security intercepts every incoming HTTP request *before* it can reach any Controller class.
* **Interceptor Checkpoint:** `doFilterInternal` acts as the security checkpoint:
  1. It reads the `Authorization` header.
  2. If the header starts with `"Bearer "`, it extracts the token string.
  3. It calls `JwtUtil.validateToken` to mathematically verify the signature and check the expiration date.
  4. If valid, it extracts the user ID, subject, and roles using `JwtUtil.getAuthentication()`.
  5. It builds a `CustomUserPrincipal`, wraps it in a `UsernamePasswordAuthenticationToken`, and sets it in Spring Security's thread-local `SecurityContextHolder`.
  6. Only after this context is set does it call `chain.doFilter(request, response)` to let the request pass forward into the target Controller.

### 4. OAuth2 Redirect & Handshake Flow (How it reaches Success Handler)
When a user logs in via OAuth, the client redirects to the backend initiation API, and Spring Security handles the provider handshake under the hood. Here is the step-by-step pathway:

```
[User Click] ──> GET /oauth2/authorization/google (Spring Endpoint)
                       │
                       ▼  (Spring redirects browser to provider)
             [Google / GitHub Login Consent Screen]
                       │
                       ▼  (User authorizes -> Provider redirects back)
             GET /login/oauth2/code/google?code=AUTHORIZATION_CODE
                       │
                       ▼  (Intercepted by Spring OAuth2LoginAuthenticationFilter)
             Server-to-Server exchange: code ──> Access Token
                       │
                       ▼
             Server-to-Server request: Load user profile JSON
                       │
                       ▼  (Authentication successfully resolved)
             OAuthSuccessHandler.onAuthenticationSuccess()
```

1. **Initiation:** The client initiates authentication by requesting `http://localhost:8081/oauth2/authorization/google`. Spring's `OAuth2AuthorizationRequestRedirectFilter` intercepts this and redirects the user's browser to the Google login screen.
2. **Provider Callback:** The user logs in and consents. Google redirects the user's browser back to our application callback: `http://localhost:8081/login/oauth2/code/google?code=AUTHORIZATION_CODE`.
3. **Internal Exchanges:** Spring Security's **`OAuth2LoginAuthenticationFilter`** intercepts this callback:
   - It takes the returned `code` and exchanges it for a Google Access Token (server-to-server API call).
   - It uses that Google Access Token to query Google's user profile API (server-to-server API call) to get the user's email.
4. **Triggering the Success Handler:** Once Spring validates the profile data and completes the authentication, it invokes the custom success handler bean registered in `SecurityConfig` (`.successHandler(oAuthSuccessHandler)`).
5. **Redirection & Invalidation:** Inside `OAuthSuccessHandler.onAuthenticationSuccess()`, we extract the email, auto-create a user profile in our database (setting placeholders for mobile/password), generate our own app JWTs, clear context/http sessions, and redirect back to the React frontend with the tokens.
