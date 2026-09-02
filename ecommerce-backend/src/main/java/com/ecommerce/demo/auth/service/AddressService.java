package com.ecommerce.demo.auth.service;

import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.ecommerce.demo.auth.dto.AddressRequest;
import com.ecommerce.demo.auth.dto.AddressResponse;
import com.ecommerce.demo.auth.entity.Address;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.repository.AddressRepository;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.exception.ResourceNotFoundException;

@Service
public class AddressService {

	private final AddressRepository addressRepository;
	private final UserRepository userRepository;

	public AddressService(AddressRepository addressRepository, UserRepository userRepository) {
		this.addressRepository = addressRepository;
		this.userRepository = userRepository;
	}

	public List<AddressResponse> getUserAddresses(Long userId) {
		return addressRepository.findByUserId(userId).stream()
				.map(this::mapToResponse)
				.collect(Collectors.toList());
	}

	@Transactional
	public AddressResponse addAddress(Long userId, AddressRequest request) {
		User user = userRepository.findById(userId)
				.orElseThrow(() -> new ResourceNotFoundException("User not found"));

		Address address = new Address();
		address.setUser(user);
		address.setHouseNo(request.getHouseNo());
		address.setStreet(request.getStreet());
		address.setLandmark(request.getLandmark());
		address.setCity(request.getCity());
		address.setState(request.getState());
		address.setPincode(request.getPincode());

		// If this is the user's first address, make it default automatically
		List<Address> existingAddresses = addressRepository.findByUserId(userId);
		if (existingAddresses.isEmpty() || request.isDefault()) {
			if (request.isDefault() && !existingAddresses.isEmpty()) {
				// Remove default from old address
				addressRepository.findByUserIdAndIsDefaultTrue(userId).ifPresent(oldDefault -> {
					oldDefault.setDefault(false);
					addressRepository.save(oldDefault);
				});
			}
			address.setDefault(true);
		} else {
			address.setDefault(false);
		}

		Address savedAddress = addressRepository.save(address);
		return mapToResponse(savedAddress);
	}

	@Transactional
	public AddressResponse setDefaultAddress(Long userId, Long addressId) {
		Address newDefault = addressRepository.findByIdAndUserId(addressId, userId)
				.orElseThrow(() -> new ResourceNotFoundException("Address not found or does not belong to user"));

		addressRepository.findByUserIdAndIsDefaultTrue(userId).ifPresent(oldDefault -> {
			oldDefault.setDefault(false);
			addressRepository.save(oldDefault);
		});

		newDefault.setDefault(true);
		Address savedAddress = addressRepository.save(newDefault);
		return mapToResponse(savedAddress);
	}

	private AddressResponse mapToResponse(Address address) {
		AddressResponse response = new AddressResponse();
		response.setId(address.getId());
		response.setHouseNo(address.getHouseNo());
		response.setStreet(address.getStreet());
		response.setLandmark(address.getLandmark());
		response.setCity(address.getCity());
		response.setState(address.getState());
		response.setPincode(address.getPincode());
		response.setDefault(address.isDefault());
		return response;
	}
}
