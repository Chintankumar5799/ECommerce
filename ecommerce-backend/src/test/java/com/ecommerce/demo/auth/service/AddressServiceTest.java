package com.ecommerce.demo.auth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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

    private AddressRequest sampleRequest;

    @BeforeEach
    void setUp() {
        sampleUser = new User();

        sampleUser.setId(1L);
        sampleUser.setEmail("test@example.com");

        sampleRequest = new AddressRequest();

        sampleRequest.setHouseNo("123");
        sampleRequest.setCity("city");
        sampleRequest.setPincode("123456");
        sampleRequest.setDefault(false);
    }

@Test
    @DisplayName("Should automatically set default to TRUE if it is the user's first address")
    void addAddress_FirstAddress_ShouldSetDefaultTrue() {
        
        // when user ask for address 1
        when(userRepository.findById(1L)).thenReturn(Optional.of(sampleUser));

        // when ask for existing address emptyList []
        when(addressRepository.findByUserId(1L)).thenReturn(Collections.emptyList());

        // When addressRepository.save() is called , return the address with id 100

        when(addressRepository.save(any(Address.class))).thenAnswer(invocation ->{
            Address saved = invocation.getArgument(0);
            saved.setId(100L);
            return saved;
        });

            // 2. ACT (Call the real service method you are testing)
        AddressResponse response = addressService.addAddress(1L, sampleRequest);
        // 3. ASSERT (Check if your code behaved correctly!)
        assertNotNull(response); // Response should not be null
        assertTrue(response.isDefault()); // Since it was their 1st address, it MUST be set to true!
        
        // Verify that save() was called on addressRepository exactly ONCE
        verify(addressRepository, times(1)).save(any(Address.class));
   
}
