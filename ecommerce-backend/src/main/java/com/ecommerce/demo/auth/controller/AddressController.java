package com.ecommerce.demo.auth.controller;

import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import com.ecommerce.demo.auth.dto.AddressRequest;
import com.ecommerce.demo.auth.dto.AddressResponse;
import com.ecommerce.demo.auth.service.AddressService;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/addresses/v1")
public class AddressController {

	private final AddressService addressService;

	public AddressController(AddressService addressService) {
		this.addressService = addressService;
	}

	@GetMapping
	public ResponseEntity<List<AddressResponse>> getUserAddresses(
			@AuthenticationPrincipal com.ecommerce.demo.auth.dto.CustomUserPrincipal principal) {
		return ResponseEntity.ok(addressService.getUserAddresses(principal.getUserId()));
	}

	@PostMapping
	public ResponseEntity<AddressResponse> addAddress(
			@AuthenticationPrincipal com.ecommerce.demo.auth.dto.CustomUserPrincipal principal,
			@Valid @RequestBody AddressRequest request) {
		return ResponseEntity.ok(addressService.addAddress(principal.getUserId(), request));
	}

	@PutMapping("/{addressId}/default")
	public ResponseEntity<AddressResponse> setDefaultAddress(
			@AuthenticationPrincipal com.ecommerce.demo.auth.dto.CustomUserPrincipal principal,
			@PathVariable Long addressId) {
		return ResponseEntity.ok(addressService.setDefaultAddress(principal.getUserId(), addressId));
	}
}
