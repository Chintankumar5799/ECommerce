package com.ecommerce.demo.auth.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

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

import jakarta.servlet.http.HttpServletRequest;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthenticationManager authenticationManager;

    @Mock
    private UserService userService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtUtil jwtUtil;

    @Mock
    private SecurityConfig securityConfig;

    @Mock
    private TokenRepository tokenRepository;

    @Mock
    private TokenBlacklistService tokenService;

    @Mock
    private HttpServletRequest httpServletRequest;

    @InjectMocks
    private AuthController authController;

    private User sampleUser;

    @BeforeEach
    void setUp() {
        sampleUser = new User();
        sampleUser.setId(101L);
        sampleUser.setEmail("test@example.com");
    }

    @Test
    @DisplayName("registerUser() - Returns 200 OK and registers user with ROLE_BUYER")
    void registerUser_Success() {
        RegisterRequest registerRequest = new RegisterRequest();
        registerRequest.setEmail("test@example.com");
        registerRequest.setPassword("Secret@123");

        ResponseEntity<?> response = authController.registerUser(registerRequest);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("User register Successfully", response.getBody());
        verify(userService).register(registerRequest, AppConstants.ROLE_BUYER);
    }

    @Test
    @DisplayName("login() - Returns 200 OK with tokens when authentication is successful")
    void login_Success() {
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("test@example.com");
        loginRequest.setPassword("Secret@123");

        UserDetails userDetails = org.springframework.security.core.userdetails.User.builder()
                .username("test@example.com")
                .password("encodedPass")
                .roles("BUYER")
                .build();

        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(userDetails);
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenReturn(authentication);
        when(userService.findByEmail("test@example.com")).thenReturn(sampleUser);
        when(jwtUtil.generateToken(userDetails, 101L)).thenReturn("mock-access-token");
        when(jwtUtil.generateRefreshToken(userDetails, 101L)).thenReturn("mock-refresh-token");

        ResponseEntity<?> response = authController.login(loginRequest);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody() instanceof AuthenticationResponse);
        AuthenticationResponse authResponse = (AuthenticationResponse) response.getBody();
        assertEquals("mock-access-token", authResponse.getAccessToken());
        assertEquals("mock-refresh-token", authResponse.getRefreshToken());
        assertEquals(101L, authResponse.getUserId());
    }

    @Test
    @DisplayName("login() - Returns 401 when BadCredentialsException is thrown")
    void login_BadCredentials() {
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("test@example.com");
        loginRequest.setPassword("WrongPassword");

        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        ResponseEntity<?> response = authController.login(loginRequest);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("Invalid email or password", response.getBody());
    }

    @Test
    @DisplayName("login() - Returns 500 when user is not found in repository")
    void login_UserNotFoundInRepo() {
        LoginRequest loginRequest = new LoginRequest();
        loginRequest.setEmail("test@example.com");
        loginRequest.setPassword("Secret@123");

        UserDetails userDetails = mock(UserDetails.class);
        Authentication authentication = mock(Authentication.class);
        when(authentication.getPrincipal()).thenReturn(userDetails);
        when(authenticationManager.authenticate(any())).thenReturn(authentication);
        when(userService.findByEmail("test@example.com")).thenReturn(null);

        ResponseEntity<?> response = authController.login(loginRequest);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals("User not found in repository", response.getBody());
    }

    @Test
    @DisplayName("refresh() - Returns 200 OK with new tokens on valid refresh token")
    void refresh_Success() {
        String oldRefreshToken = "valid-refresh-token";
        Map<String, String> body = Map.of("refreshToken", oldRefreshToken);

        CustomUserPrincipal principal = new CustomUserPrincipal(
                "test@example.com",
                "pass",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_BUYER")),
                101L
        );

        when(jwtUtil.validateRefreshToken(oldRefreshToken)).thenReturn(true);
        when(jwtUtil.getJtiFromToken(oldRefreshToken)).thenReturn("jti-1234");
        when(tokenService.isBlacklisted("jti-1234")).thenReturn(false);
        when(jwtUtil.getAuthentication(oldRefreshToken)).thenReturn(principal);
        when(jwtUtil.generateToken(principal, 101L)).thenReturn("new-access-token");
        when(jwtUtil.generateRefreshToken(principal, 101L)).thenReturn("new-refresh-token");
        when(jwtUtil.getExpirationFromToken(oldRefreshToken)).thenReturn(new Date(System.currentTimeMillis() + 60000));

        ResponseEntity<?> response = authController.refresh(body);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody() instanceof AuthenticationResponse);
        AuthenticationResponse authResponse = (AuthenticationResponse) response.getBody();
        assertEquals("new-access-token", authResponse.getAccessToken());
        assertEquals("new-refresh-token", authResponse.getRefreshToken());
        assertEquals(101L, authResponse.getUserId());

        verify(tokenService).blacklistToken(eq("jti-1234"), anyLong());
    }

    @Test
    @DisplayName("refresh() - Returns 400 Bad Request when refreshToken is missing or empty")
    void refresh_MissingToken() {
        ResponseEntity<?> emptyMapResponse = authController.refresh(Collections.emptyMap());
        assertEquals(HttpStatus.BAD_REQUEST, emptyMapResponse.getStatusCode());
        assertEquals("Refresh token is required", emptyMapResponse.getBody());

        Map<String, String> blankMap = new HashMap<>();
        blankMap.put("refreshToken", "   ");
        ResponseEntity<?> blankResponse = authController.refresh(blankMap);
        assertEquals(HttpStatus.BAD_REQUEST, blankResponse.getStatusCode());
    }

    @Test
    @DisplayName("refresh() - Returns 401 when refresh token is blacklisted/revoked")
    void refresh_BlacklistedToken() {
        String token = "revoked-token";
        Map<String, String> body = Map.of("refreshToken", token);

        when(jwtUtil.validateRefreshToken(token)).thenReturn(true);
        when(jwtUtil.getJtiFromToken(token)).thenReturn("blacklisted-jti");
        when(tokenService.isBlacklisted("blacklisted-jti")).thenReturn(true);

        ResponseEntity<?> response = authController.refresh(body);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("Refresh token has been revoked/logged out", response.getBody());
    }

    @Test
    @DisplayName("refresh() - Returns 403 when refresh token is invalid or expired")
    void refresh_InvalidOrExpiredToken() {
        String token = "invalid-token";
        Map<String, String> body = Map.of("refreshToken", token);

        when(jwtUtil.validateRefreshToken(token)).thenReturn(false);

        ResponseEntity<?> response = authController.refresh(body);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals("Invalid or expired refresh token", response.getBody());
    }

    @Test
    @DisplayName("oauthSuccess() - Returns 200 OK with AuthenticationResponse")
    void oauthSuccess_Success() {
        ResponseEntity<?> response = authController.oauthSuccess("access123", "refresh123");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody() instanceof AuthenticationResponse);
        AuthenticationResponse authResponse = (AuthenticationResponse) response.getBody();
        assertEquals("access123", authResponse.getAccessToken());
        assertEquals("refresh123", authResponse.getRefreshToken());
    }

    @Test
    @DisplayName("verifyEmail() - Successfully verifies email when token is valid and unexpired")
    void verifyEmail_Success() {
        String tokenStr = "valid-token";
        VerificationToken token = new VerificationToken();
        token.setToken(tokenStr);
        token.setUser(sampleUser);
        token.setExpiryDate(LocalDateTime.now().plusMinutes(10));

        when(tokenRepository.findByToken(tokenStr)).thenReturn(token);

        ResponseEntity<?> response = authController.verifyEmail(tokenStr);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Email verified successfully! You can now log in.", response.getBody());
        assertTrue(sampleUser.isEmailVerified());
        verify(userRepository).save(sampleUser);
        verify(tokenRepository).delete(token);
    }

    @Test
    @DisplayName("verifyEmail() - Returns 400 Bad Request when token is not found")
    void verifyEmail_InvalidToken() {
        when(tokenRepository.findByToken("invalid-token")).thenReturn(null);

        ResponseEntity<?> response = authController.verifyEmail("invalid-token");

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Invalid verification token.", response.getBody());
        verify(userRepository, never()).save(any());
        verify(tokenRepository, never()).delete(any());
    }

    @Test
    @DisplayName("verifyEmail() - Returns 400 Bad Request when token is expired")
    void verifyEmail_ExpiredToken() {
        String tokenStr = "expired-token";
        VerificationToken token = new VerificationToken();
        token.setToken(tokenStr);
        token.setUser(sampleUser);
        token.setExpiryDate(LocalDateTime.now().minusMinutes(5));

        when(tokenRepository.findByToken(tokenStr)).thenReturn(token);

        ResponseEntity<?> response = authController.verifyEmail(tokenStr);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Token has expired.", response.getBody());
        assertFalse(sampleUser.isEmailVerified());
        verify(userRepository, never()).save(any());
        verify(tokenRepository, never()).delete(any());
    }

    @Test
    @DisplayName("logout() - Returns 400 Bad Request when Authorization header is missing or does not start with Bearer")
    void logout_MissingAuthHeader() {
        when(httpServletRequest.getHeader("Authorization")).thenReturn(null);

        ResponseEntity<?> response = authController.logout(httpServletRequest, null);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Missing Authorization Header", response.getBody());
    }

    @Test
    @DisplayName("logout() - Successfully blacklists access and refresh tokens and returns 200 OK")
    void logout_Success() {
        when(httpServletRequest.getHeader("Authorization")).thenReturn("Bearer access-token-xyz");
        when(jwtUtil.getJtiFromToken("access-token-xyz")).thenReturn("access-jti");
        when(jwtUtil.getExpirationFromToken("access-token-xyz")).thenReturn(new Date(System.currentTimeMillis() + 60000));

        Map<String, String> body = Map.of("refreshToken", "refresh-token-xyz");
        when(jwtUtil.validateRefreshToken("refresh-token-xyz")).thenReturn(true);
        when(jwtUtil.getJtiFromToken("refresh-token-xyz")).thenReturn("refresh-jti");
        when(jwtUtil.getExpirationFromToken("refresh-token-xyz")).thenReturn(new Date(System.currentTimeMillis() + 120000));

        ResponseEntity<?> response = authController.logout(httpServletRequest, body);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Logged out successfully", response.getBody());

        verify(tokenService).blacklistToken(eq("access-jti"), anyLong());
        verify(tokenService).blacklistToken(eq("refresh-jti"), anyLong());
    }

    @Test
    @DisplayName("resendVerification() - Successfully delegates to userService")
    void resendVerification_Success() {
        String email = "test@example.com";

        ResponseEntity<?> response = authController.resendVerification(email);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Verification email sent successfully!", response.getBody());
        verify(userService).resendVerificationEmail(email);
    }
}

