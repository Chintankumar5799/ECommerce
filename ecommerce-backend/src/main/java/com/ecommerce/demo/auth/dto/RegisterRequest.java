package com.ecommerce.demo.auth.dto;

import java.time.Instant;

import org.springframework.data.annotation.LastModifiedDate;

import com.ecommerce.demo.auth.entity.Address;
import jakarta.validation.constraints.*;

import java.util.List;

public class RegisterRequest {

	@NotBlank(message = "Email is required")
	@Email(message = "Invalid email format")
	@Size(max = 150, message = "Email must not exceed 150 characters")
	private String email;

	@NotBlank(message = "Password is required")
	@Pattern(regexp = "^(?=.*[A-Z])(?=.*[a-z])(?=.*[@$!%*?&])[A-Za-z\\d@$!%*?&]{8,14}$", message = "Password must be 8-14 characters with at least one uppercase, one lowercase, and one special character.")
	// @Size(min = 8, max = 255, message = "Password must be at least 8 characters")
	private String password;

	@NotBlank(message = "Mobile number is required")
	@Pattern(regexp = "^[6-9]\\d{9}$", message = "Mobile number must be 10 digits starting with 6, 7, 8 or 9")
	private String mobileNumber;

	@NotNull(message = "Address is required")
	private List<Address> address;

	public String getEmail() {
		return email;
	}

	public void setEmail(String email) {
		this.email = email;
	}

	public String getPassword() {
		return password;
	}

	public void setPassword(String password) {
		this.password = password;
	}

	public String getMobileNumber() {
		return mobileNumber;
	}

	public void setMobileNumber(String mobileNumber) {
		this.mobileNumber = mobileNumber;
	}

	public List<Address> getAddress() {
		return address;
	}

	public void setAddress(List<Address> address) {
		this.address = address;
	}

	// public boolean isEnabled() {
	// return enabled;
	// }
	// public void setEnabled(boolean enabled) {
	// this.enabled = enabled;
	// }

	// public boolean isDeleted() {
	// return deleted;
	// }
	// public void setDeleted(boolean deleted) {
	// this.deleted = deleted;
	// }
	// public Instant getCreatedAt() {
	// return createdAt;
	// }
	// public void setCreatedAt(Instant createdAt) {
	// this.createdAt = createdAt;
	// }
	// public Instant getUpdatedAt() {
	// return updatedAt;
	// }
	// public void setUpdatedAt(Instant updatedAt) {
	// this.updatedAt = updatedAt;
	// }

}
