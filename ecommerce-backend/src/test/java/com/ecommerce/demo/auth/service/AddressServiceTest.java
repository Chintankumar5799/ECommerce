package com.ecommerce.demo.auth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ecommerce.demo.auth.dto.AddressRequest;
import com.ecommerce.demo.auth.dto.AddressResponse;
import com.ecommerce.demo.auth.entity.Address;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.repository.AddressRepository;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.exception.ResourceNotFoundException;

@ExtendWith(MockitoExtension.class)
class AddressServiceTest {

    @Mock
    private AddressRepository addressRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private AddressService addressService;

    private User sampleUser;
    private Address sampleAddress;

    @BeforeEach
    void setUp() {
        sampleUser = new User();
        sampleUser.setId(1L);
        sampleUser.setEmail("user@example.com");

        sampleAddress = new Address();
        sampleAddress.setId(10L);
        sampleAddress.setUser(sampleUser);
        sampleAddress.setHouseNo("42");
        sampleAddress.setStreet("Baker Street");
        sampleAddress.setLandmark("Near Park");
        sampleAddress.setCity("London");
        sampleAddress.setState("Greater London");
        sampleAddress.setPincode("123456");
        sampleAddress.setDefault(true);
    }

    @Test
    @DisplayName("getUserAddresses() - Returns mapped list of AddressResponse")
    void getUserAddresses_Success() {
        when(addressRepository.findByUserId(1L)).thenReturn(List.of(sampleAddress));

        List<AddressResponse> responses = addressService.getUserAddresses(1L);

        assertNotNull(responses);
        assertEquals(1, responses.size());
        AddressResponse res = responses.get(0);
        assertEquals(10L, res.getId());
        assertEquals("42", res.getHouseNo());
        assertEquals("Baker Street", res.getStreet());
        assertEquals("Near Park", res.getLandmark());
        assertEquals("London", res.getCity());
        assertEquals("Greater London", res.getState());
        assertEquals("123456", res.getPincode());
        assertTrue(res.isDefault());
    }

    @Test
    @DisplayName("addAddress() - First address is automatically set as default")
    void addAddress_FirstAddress_AutomaticallyDefault() {
        AddressRequest request = new AddressRequest();
        request.setHouseNo("101");
        request.setStreet("First Ave");
        request.setLandmark("Near Hospital");
        request.setCity("Metropolis");
        request.setState("State");
        request.setPincode("654321");
        request.setDefault(false); // User did not request default, but existing is empty

        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(addressRepository.findByUserId(1L)).thenReturn(Collections.emptyList());
        when(addressRepository.save(any(Address.class))).thenAnswer(invocation -> {
            Address a = invocation.getArgument(0);
            a.setId(11L);
            return a;
        });

        AddressResponse response = addressService.addAddress(1L, request);

        assertNotNull(response);
        assertEquals(11L, response.getId());
        assertTrue(response.isDefault(), "First address should be default automatically");

        ArgumentCaptor<Address> captor = ArgumentCaptor.forClass(Address.class);
        verify(addressRepository).save(captor.capture());
        assertTrue(captor.getValue().isDefault());
        assertEquals(sampleUser, captor.getValue().getUser());
    }

    @Test
    @DisplayName("addAddress() - When marked default and existing addresses present, clears old default")
    void addAddress_MarkedDefault_ClearsOldDefault() {
        AddressRequest request = new AddressRequest();
        request.setHouseNo("202");
        request.setStreet("Second Ave");
        request.setPincode("654321");
        request.setDefault(true);

        Address existingDefault = new Address();
        existingDefault.setId(10L);
        existingDefault.setDefault(true);

        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));
        when(addressRepository.findByUserId(1L)).thenReturn(List.of(existingDefault));
        when(addressRepository.findByUserIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(existingDefault));
        when(addressRepository.save(any(Address.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AddressResponse response = addressService.addAddress(1L, request);

        assertTrue(response.isDefault());
        assertFalse(existingDefault.isDefault(), "Old default address should be set to false");
        verify(addressRepository).save(existingDefault);
    }

    @Test
    @DisplayName("addAddress() - Throws ResourceNotFoundException when user is not found")
    void addAddress_UserNotFound_ThrowsException() {
        AddressRequest request = new AddressRequest();

        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                addressService.addAddress(999L, request));

        verify(addressRepository, never()).save(any());
    }

    @Test
    @DisplayName("setDefaultAddress() - Clears previous default and sets new address as default")
    void setDefaultAddress_Success() {
        Address oldDefault = new Address();
        oldDefault.setId(10L);
        oldDefault.setDefault(true);

        Address newDefault = new Address();
        newDefault.setId(20L);
        newDefault.setDefault(false);

        when(addressRepository.findByIdAndUserId(20L, 1L)).thenReturn(Optional.of(newDefault));
        when(addressRepository.findByUserIdAndIsDefaultTrue(1L)).thenReturn(Optional.of(oldDefault));
        when(addressRepository.save(any(Address.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AddressResponse response = addressService.setDefaultAddress(1L, 20L);

        assertTrue(response.isDefault());
        assertFalse(oldDefault.isDefault());
        assertTrue(newDefault.isDefault());
        verify(addressRepository).save(oldDefault);
        verify(addressRepository).save(newDefault);
    }

    @Test
    @DisplayName("setDefaultAddress() - Throws ResourceNotFoundException when address not found or belongs to another user")
    void setDefaultAddress_NotFound_ThrowsException() {
        when(addressRepository.findByIdAndUserId(999L, 1L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                addressService.setDefaultAddress(1L, 999L));

        verify(addressRepository, never()).save(any());
    }
}

