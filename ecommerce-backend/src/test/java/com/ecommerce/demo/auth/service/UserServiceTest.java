package com.ecommerce.demo.auth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.ecommerce.demo.auth.dto.AppConstants;
import com.ecommerce.demo.auth.dto.RegisterRequest;
import com.ecommerce.demo.auth.entity.Address;
import com.ecommerce.demo.auth.entity.Role;
import com.ecommerce.demo.auth.entity.User;
import com.ecommerce.demo.auth.entity.UserStatus;
import com.ecommerce.demo.auth.repository.RoleRepository;
import com.ecommerce.demo.auth.repository.TokenRepository;
import com.ecommerce.demo.auth.repository.UserRepository;
import com.ecommerce.demo.config.VerificationToken;
import com.ecommerce.demo.exception.ResourceNotFoundException;
import com.ecommerce.demo.exception.UserAlreadyExistsException;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private TokenRepository tokenRepository;

    @Mock
    private MailSender mailSender;

    @InjectMocks
    private UserService userService;

    private Role buyerRole;
    private Role sellerRole;

    @BeforeEach
    void setUp() {
        buyerRole = new Role();
        buyerRole.setId(1);
        buyerRole.setRoleName(AppConstants.ROLE_BUYER);

        sellerRole = new Role();
        sellerRole.setId(2);
        sellerRole.setRoleName(AppConstants.ROLE_SELLER);
    }

    @Test
    @DisplayName("register() - Successfully registers a Buyer with APPROVED status and sends verification email")
    void register_Buyer_Success() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("buyer@example.com");
        request.setPassword("Password@123");
        request.setMobileNumber("9876543210");

        Address address = new Address();
        address.setHouseNo("123");
        address.setStreet("Main St");
        address.setCity("Test City");
        address.setState("Test State");
        address.setPincode("123456");
        List<Address> addressList = new ArrayList<>();
        addressList.add(address);
        request.setAddress(addressList);

        when(userRepository.findByEmail("buyer@example.com")).thenReturn(null);
        when(userRepository.findByMobileNumber("9876543210")).thenReturn(null);
        when(roleRepository.findByRoleName(AppConstants.ROLE_BUYER)).thenReturn(buyerRole);
        when(passwordEncoder.encode("Password@123")).thenReturn("encodedPassword123");

        userService.register(request, AppConstants.ROLE_BUYER);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();

        assertEquals("buyer@example.com", savedUser.getEmail());
        assertEquals("9876543210", savedUser.getMobileNumber());
        assertEquals("encodedPassword123", savedUser.getPassword());
        assertTrue(savedUser.isEnabled());
        assertFalse(savedUser.isEmailVerified());
        assertEquals(UserStatus.APPROVED, savedUser.getStatus());
        assertTrue(savedUser.getRoles().contains(buyerRole));
        assertEquals(1, savedUser.getAddress().size());
        assertEquals(savedUser, savedUser.getAddress().get(0).getUser());

        ArgumentCaptor<VerificationToken> tokenCaptor = ArgumentCaptor.forClass(VerificationToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        VerificationToken savedToken = tokenCaptor.getValue();
        assertNotNull(savedToken.getToken());
        assertEquals(savedUser, savedToken.getUser());
        assertTrue(savedToken.getExpiryDate().isAfter(LocalDateTime.now()));

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mailCaptor.capture());
        SimpleMailMessage sentMail = mailCaptor.getValue();
        assertArrayEquals(new String[]{"buyer@example.com"}, sentMail.getTo());
        assertEquals("Complete Registration!", sentMail.getSubject());
        assertTrue(sentMail.getText().contains(savedToken.getToken()));
    }

    @Test
    @DisplayName("register() - Successfully registers a Seller with PENDING status")
    void register_Seller_Success() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("seller@example.com");
        request.setPassword("Password@123");
        request.setMobileNumber("9876543211");
        request.setAddress(Collections.emptyList());

        when(userRepository.findByEmail("seller@example.com")).thenReturn(null);
        when(userRepository.findByMobileNumber("9876543211")).thenReturn(null);
        when(roleRepository.findByRoleName(AppConstants.ROLE_SELLER)).thenReturn(sellerRole);
        when(passwordEncoder.encode(anyString())).thenReturn("encodedPass");

        userService.register(request, AppConstants.ROLE_SELLER);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User savedUser = userCaptor.getValue();

        assertEquals(UserStatus.PENDING, savedUser.getStatus());
        assertTrue(savedUser.getRoles().contains(sellerRole));
    }

    @Test
    @DisplayName("register() - Throws UserAlreadyExistsException when email already exists")
    void register_DuplicateEmail_ThrowsException() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("existing@example.com");
        request.setMobileNumber("9876543210");

        when(userRepository.findByEmail("existing@example.com")).thenReturn(new User());

        assertThrows(UserAlreadyExistsException.class, () ->
                userService.register(request, AppConstants.ROLE_BUYER));

        verify(userRepository, never()).save(any(User.class));
        verify(tokenRepository, never()).save(any(VerificationToken.class));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("register() - Throws UserAlreadyExistsException when mobile number already exists")
    void register_DuplicateMobile_ThrowsException() {
        RegisterRequest request = new RegisterRequest();
        request.setEmail("unique@example.com");
        request.setMobileNumber("9876543210");

        when(userRepository.findByEmail("unique@example.com")).thenReturn(null);
        when(userRepository.findByMobileNumber("9876543210")).thenReturn(new User());

        assertThrows(UserAlreadyExistsException.class, () ->
                userService.register(request, AppConstants.ROLE_BUYER));

        verify(userRepository, never()).save(any(User.class));
        verify(tokenRepository, never()).save(any(VerificationToken.class));
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("loadUserByUsername() - Returns UserDetails when user is found")
    void loadUserByUsername_Success() {
        User user = new User();
        user.setEmail("user@example.com");
        user.setPassword("encodedPassword");
        user.setEnabled(true);
        user.getRoles().add(buyerRole);

        when(userRepository.findByEmail("user@example.com")).thenReturn(user);

        UserDetails userDetails = userService.loadUserByUsername("user@example.com");

        assertNotNull(userDetails);
        assertEquals("user@example.com", userDetails.getUsername());
        assertEquals("encodedPassword", userDetails.getPassword());
        assertTrue(userDetails.isEnabled());
        assertTrue(userDetails.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_BUYER")));
    }

    @Test
    @DisplayName("loadUserByUsername() - Throws UsernameNotFoundException when user is not found")
    void loadUserByUsername_UserNotFound_ThrowsException() {
        when(userRepository.findByEmail("notfound@example.com")).thenReturn(null);

        assertThrows(UsernameNotFoundException.class, () ->
                userService.loadUserByUsername("notfound@example.com"));
    }

    @Test
    @DisplayName("findByEmail() - Returns User entity")
    void findByEmail_Success() {
        User user = new User();
        user.setEmail("test@example.com");

        when(userRepository.findByEmail("test@example.com")).thenReturn(user);

        User result = userService.findByEmail("test@example.com");

        assertNotNull(result);
        assertEquals("test@example.com", result.getEmail());
    }

    @Test
    @DisplayName("resendVerificationEmail() - Successfully regenerates token and sends email")
    void resendVerificationEmail_Success() {
        User user = new User();
        user.setEmail("unverified@example.com");
        user.setEmailVerified(false);

        when(userRepository.findByEmail("unverified@example.com")).thenReturn(user);

        userService.resendVerificationEmail("unverified@example.com");

        verify(tokenRepository).deleteByUser(user);
        ArgumentCaptor<VerificationToken> tokenCaptor = ArgumentCaptor.forClass(VerificationToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        assertNotNull(tokenCaptor.getValue().getToken());
        assertEquals(user, tokenCaptor.getValue().getUser());

        ArgumentCaptor<SimpleMailMessage> mailCaptor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mailCaptor.capture());
        assertEquals("Resend Email verification", mailCaptor.getValue().getSubject());
        assertArrayEquals(new String[]{"unverified@example.com"}, mailCaptor.getValue().getTo());
    }

    @Test
    @DisplayName("resendVerificationEmail() - Throws ResourceNotFoundException when user not found")
    void resendVerificationEmail_UserNotFound_ThrowsException() {
        when(userRepository.findByEmail("notfound@example.com")).thenReturn(null);

        assertThrows(ResourceNotFoundException.class, () ->
                userService.resendVerificationEmail("notfound@example.com"));

        verify(tokenRepository, never()).deleteByUser(any());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("resendVerificationEmail() - Throws IllegalArgumentException when email already verified")
    void resendVerificationEmail_AlreadyVerified_ThrowsException() {
        User user = new User();
        user.setEmail("verified@example.com");
        user.setEmailVerified(true);

        when(userRepository.findByEmail("verified@example.com")).thenReturn(user);

        assertThrows(IllegalArgumentException.class, () ->
                userService.resendVerificationEmail("verified@example.com"));

        verify(tokenRepository, never()).deleteByUser(any());
        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("processOAuthPostLoginAndReturnUser() - Creates and returns new user if not existing")
    void processOAuthPostLoginAndReturnUser_NewUser_Success() {
        String oauthEmail = "oauth@google.com";
        when(userRepository.findByEmail(oauthEmail)).thenReturn(null);
        when(roleRepository.findByRoleName(AppConstants.ROLE_BUYER)).thenReturn(buyerRole);
        when(passwordEncoder.encode(anyString())).thenReturn("oauthEncodedPass");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User user = userService.processOAuthPostLoginAndReturnUser(oauthEmail);

        assertNotNull(user);
        assertEquals(oauthEmail, user.getEmail());
        assertTrue(user.isEnabled());
        assertTrue(user.getRoles().contains(buyerRole));
        verify(userRepository).save(any(User.class));
    }

    @Test
    @DisplayName("processOAuthPostLoginAndReturnUser() - Returns existing user if found")
    void processOAuthPostLoginAndReturnUser_ExistingUser_Success() {
        String oauthEmail = "existing@google.com";
        User existingUser = new User();
        existingUser.setEmail(oauthEmail);
        existingUser.getRoles().add(buyerRole);

        when(userRepository.findByEmail(oauthEmail)).thenReturn(existingUser);

        User user = userService.processOAuthPostLoginAndReturnUser(oauthEmail);

        assertNotNull(user);
        assertSame(existingUser, user);
        verify(userRepository, never()).save(any(User.class));
    }
}

