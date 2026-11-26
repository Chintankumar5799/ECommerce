package com.ecommerce.demo.auth.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class TokenBlacklistServiceTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private TokenBlacklistService tokenBlacklistService;

    @Test
    @DisplayName("blacklistToken() - Stores token in Redis when TTL is greater than 0")
    void blacklistToken_PositiveTTL_SavesInRedis() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        tokenBlacklistService.blacklistToken("sample-jti", 5000L);

        verify(valueOperations).set("blacklist:sample-jti", "revoked", 5000L, TimeUnit.MILLISECONDS);
    }

    @Test
    @DisplayName("blacklistToken() - Does nothing when TTL is 0 or negative")
    void blacklistToken_ZeroOrNegativeTTL_DoesNotSave() {
        tokenBlacklistService.blacklistToken("sample-jti", 0L);
        tokenBlacklistService.blacklistToken("sample-jti", -100L);

        verify(redisTemplate, never()).opsForValue();
    }

    @Test
    @DisplayName("isBlacklisted() - Returns true when key exists in Redis")
    void isBlacklisted_True() {
        when(redisTemplate.hasKey("blacklist:sample-jti")).thenReturn(Boolean.TRUE);

        boolean blacklisted = tokenBlacklistService.isBlacklisted("sample-jti");

        assertTrue(blacklisted);
    }

    @Test
    @DisplayName("isBlacklisted() - Returns false when key does not exist or Redis returns null")
    void isBlacklisted_False() {
        when(redisTemplate.hasKey("blacklist:non-existent")).thenReturn(Boolean.FALSE);

        boolean blacklisted = tokenBlacklistService.isBlacklisted("non-existent");
        assertFalse(blacklisted);

        when(redisTemplate.hasKey("blacklist:null-key")).thenReturn(null);
        boolean nullCheck = tokenBlacklistService.isBlacklisted("null-key");
        assertFalse(nullCheck);
    }
}

