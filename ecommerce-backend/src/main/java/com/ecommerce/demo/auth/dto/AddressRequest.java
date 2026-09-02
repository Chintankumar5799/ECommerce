package com.ecommerce.demo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AddressRequest {
	@NotBlank(message = "House No is required")
	private String houseNo;
	
	private String street;
	private String landmark;
	private String city;
	private String state;
	
	@NotBlank(message = "Pincode is required")
	@Size(min = 6, max = 6, message = "Pincode must be exactly 6 digits")
	private String pincode;

	private boolean isDefault;

	public String getHouseNo() { return houseNo; }
	public void setHouseNo(String houseNo) { this.houseNo = houseNo; }

	public String getStreet() { return street; }
	public void setStreet(String street) { this.street = street; }

	public String getLandmark() { return landmark; }
	public void setLandmark(String landmark) { this.landmark = landmark; }

	public String getCity() { return city; }
	public void setCity(String city) { this.city = city; }

	public String getState() { return state; }
	public void setState(String state) { this.state = state; }

	public String getPincode() { return pincode; }
	public void setPincode(String pincode) { this.pincode = pincode; }

	public boolean isDefault() { return isDefault; }
	public void setDefault(boolean isDefault) { this.isDefault = isDefault; }
}
