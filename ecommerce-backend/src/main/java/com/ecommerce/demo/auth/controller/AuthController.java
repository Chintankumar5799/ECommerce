package com.ecommerce.demo.auth.controller;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.demo.auth.dto.AppConstants;
import com.ecommerce.demo.auth.dto.AuthenticationResponse;
import com.ecommerce.demo.auth.dto.CustomUserPrincipal;
import com.ecommerce.demo.auth.dto.LoginRequest;
import com.ecommerce.demo.auth.dto.RegisterRequest;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.repository.TokenRepository;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.auth.service.TokenBlacklistService;
import com.ecommerce.demo.auth.service.UserService;
import com.ecommerce.demo.config.JwtUtil;
import com.ecommerce.demo.config.SecurityConfig;
import com.ecommerce.demo.config.VerificationToken;

import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

	private final UserService userService;

	private final UserRepository userRepository;

	private final JwtUtil jwtUtil;

	private final AuthenticationManager authenticationManager;

	private final SecurityConfig securityConfig;

	private final TokenRepository tokenRepository;

	private final TokenBlacklistService tokenService;

	private static final Logger log = LoggerFactory.getLogger(AuthController.class);

	public AuthController(AuthenticationManager authenticationManager, UserService userService,
			UserRepository userRepository, JwtUtil jwtUtil, SecurityConfig securityConfig,
			TokenRepository tokenRepository, TokenBlacklistService tokenService) {
		this.authenticationManager = authenticationManager;
		this.userService = userService;
		this.userRepository = userRepository;
		this.jwtUtil = jwtUtil;
		this.securityConfig = securityConfig;
		this.tokenRepository = tokenRepository;
		this.tokenService = tokenService;
	}

	@PostMapping(value = { "/v1/register", "/register" }, consumes = "application/json", produces = "application/json")
	@RateLimiter(name = "authRateLimiter")
	public ResponseEntity<?> registerUser(@Valid @RequestBody RegisterRequest registerRequest) {
		userService.register(registerRequest, AppConstants.ROLE_BUYER);
		return ResponseEntity.ok("User register Successfully");
	}

	// Register and Login fallback method

	public ResponseEntity<?> registerFallback(RegisterRequest request, RequestNotPermitted ex) {
		log.warn("Rate limit exceeded for register request from IP: {}", request.getEmail());
		return ResponseEntity.status(429).body("Too Many Requests. Please try again later.");
	}

	public ResponseEntity<?> loginFallback(LoginRequest request, RequestNotPermitted ex) {
		log.warn("Rate limit exceeded for login request from IP: {}", request.getEmail());
		return ResponseEntity.status(429).body("Too Many Requests. Please try again later.");
	}

	@PostMapping(value = { "/v1/login", "/login" })
	@RateLimiter(name = "authRateLimiter")
	public ResponseEntity<?> login(@Valid @RequestBody LoginRequest request) {
		try {

			// Authenticate user
			Authentication authentication = authenticationManager.authenticate(
					new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword()));

			// UserDetails userDetails = userService.loadUserByUsername(request.getEmail());

			UserDetails userDetails = (UserDetails) authentication.getPrincipal();

			log.debug("User just logged in successfully with email id {} ", request.getEmail());

			User user = userService.findByEmail(request.getEmail());

			if (user == null) {
				log.error("User found by service but not by repository in controller!");
				return ResponseEntity.status(500).body("User not found in repository");
			}

			Long userId = user.getId();
			// Generate JWT
			String accessToken = jwtUtil.generateToken(userDetails, userId);
			String refreshToken = jwtUtil.generateRefreshToken(userDetails, userId);

			log.info("User ID: " + user.getId());

			AuthenticationResponse response = new AuthenticationResponse(accessToken, refreshToken, user.getId());

			return ResponseEntity.ok(response);
		} catch (org.springframework.security.authentication.BadCredentialsException e) {
			log.warn("User just logged in with bad credential with email id {} ", request.getEmail());
			return ResponseEntity.status(401).body("Invalid email or password");
		} catch (Exception e) {
			log.error("Authentication error with email id {} ", request.getEmail());
			// e.printStackTrace();
			return ResponseEntity.status(500).body("Authentication error: " + e.getMessage());
		}
	}

	@PostMapping(value = { "/v1/refresh", "/refresh" })
	@RateLimiter(name = "authRateLimiter")
	public ResponseEntity<?> refresh(@RequestBody Map<String, String> request) {
		String refreshToken = request.get("refreshToken");

		if (refreshToken == null || refreshToken.isBlank()) {
			return ResponseEntity.badRequest().body("Refresh token is required");
		}

		if (jwtUtil.validateRefreshToken(refreshToken)) {
			String refreshJti = jwtUtil.getJtiFromToken(refreshToken);

			// Check refresh token is blcklisted in Redis
			if (tokenService.isBlacklisted(refreshJti)) {
				log.warn("Attempt to use revoked refresh token : {}", refreshJti);

				return ResponseEntity.status(401).body("Refresh token has been revoked/logged out");
			}
			CustomUserPrincipal principal = jwtUtil.getAuthentication(refreshToken);
			// UserDetails userDetails = userService.loadUserByUsername(username);
			// log.info("Refresh token request raised by {} ....",
			// userDetails.getUsername());

			Long userId = principal.getUserId();
			String username = principal.getUsername();

			// Generate new aceess and refresh token
			String newAccessToken = jwtUtil.generateToken(principal, userId);
			String newRefreshToken = jwtUtil.generateRefreshToken(principal, userId);

			// Balcklist old refresh token
			Date expiration = jwtUtil.getExpirationFromToken(refreshToken);
			long remainingTimeMs = expiration.getTime() - System.currentTimeMillis();
			tokenService.blacklistToken(refreshJti, remainingTimeMs);
			log.info("Refresh token rotated successfully for user ID: {}", userId);

			AuthenticationResponse response = new AuthenticationResponse(newAccessToken, newRefreshToken, userId);
			return ResponseEntity.ok(response);
		}

		// log.warn("Refresh token request cancelled for ....",request);
		return ResponseEntity.status(403).body("Invalid or expired refresh token");
	}

	@GetMapping("/v1/oauth-success")
	public ResponseEntity<?> oauthSuccess(@RequestParam String accessToken,
			@RequestParam String refreshToken) {
		AuthenticationResponse response = new AuthenticationResponse();
		response.setAccessToken(accessToken);
		response.setRefreshToken(refreshToken);
		return ResponseEntity.ok(response);
	}

	@GetMapping("/verify-email")
	@RateLimiter(name = "authRateLimiter")
	public ResponseEntity<?> verifyEmail(@RequestParam("token") String token) {
		VerificationToken verificationToken = tokenRepository.findByToken(token);

		if (verificationToken == null) {
			return ResponseEntity.badRequest().body("Invalid verification token.");

		}

		if (verificationToken.getExpiryDate().isBefore(LocalDateTime.now())) {
			return ResponseEntity.badRequest().body("Token has expired.");
		}
		// Token is valid! Update the user.
		User user = verificationToken.getUser();
		user.setEmailVerified(true);
		userRepository.save(user);
		// Optional: Delete the token so it can't be reused
		tokenRepository.delete(verificationToken);
		return ResponseEntity.ok("Email verified successfully! You can now log in.");
	}

	@PostMapping("/v1/logout")
	public ResponseEntity<?> logout(HttpServletRequest request,
			@RequestBody(required = false) Map<String, String> body) {

		// Blacklist Access token
		String authHeader = request.getHeader("Authorization");
		if (authHeader == null || !authHeader.startsWith("Bearer ")) {
			return ResponseEntity.badRequest().body("Missing Authorization Header");
		}

		String accessToken = authHeader.substring(7);

		try {
			String jti = jwtUtil.getJtiFromToken(accessToken);
			Date expiration = jwtUtil.getExpirationFromToken(accessToken);
			long remainingTimeMs = expiration.getTime() - System.currentTimeMillis();

			tokenService.blacklistToken(jti, remainingTimeMs);

		} catch (Exception e) {
			log.warn("Access token invalid during logout: {}", e.getMessage());

		}

		// Blacklist Refreshtoken
		if (body != null && body.containsKey("refreshToken")) {
			String refreshToken = body.get("refreshToken");
			try {
				if (jwtUtil.validateRefreshToken(refreshToken)) {
					String refreshJti = jwtUtil.getJtiFromToken(refreshToken);
					Date expiration = jwtUtil.getExpirationFromToken(refreshToken);
					long remainingTimeMs = expiration.getTime() - System.currentTimeMillis();

					tokenService.blacklistToken(refreshJti, remainingTimeMs);
				}
			} catch (Exception e) {
				log.warn("Refresh token invalid during logout");
			}

		}
		return ResponseEntity.ok("Logged out successfully");

	}

	@PostMapping("/v1/resend-verification")
	public ResponseEntity<?> resendVerification(@RequestParam String email) {
		userService.resendVerificationEmail(email);
		return ResponseEntity.ok("Verification email sent successfully!");
	}
}
