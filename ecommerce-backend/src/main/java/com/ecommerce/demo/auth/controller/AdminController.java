package com.ecommerce.demo.auth.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ecommerce.demo.auth.dto.AppConstants;
import com.ecommerce.demo.auth.dto.RegisterRequest;
import com.ecommerce.demo.auth.service.UserService;

import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/auth")
public class AdminController {

	// Admin and Seller Details
	private static final Logger log = LoggerFactory.getLogger(AdminController.class);

	@Autowired
	private UserService userService;

	@PostMapping(value = "/v1/sellerRegister", consumes = "application/json", produces = "application/json")
	@RateLimiter(name = "authRateLimiter")
	public String registerSeller(@Valid @RequestBody RegisterRequest registerRequest) {
		log.info("Registering new seller: {}", registerRequest.getEmail());
		userService.register(registerRequest, AppConstants.ROLE_SELLER);
		return "Your account is pending for Approval!";
	}

}
