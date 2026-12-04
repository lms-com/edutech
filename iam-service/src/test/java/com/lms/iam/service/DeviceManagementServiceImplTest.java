package com.lms.iam.service;

import com.lms.iam.repository.UserRepository;
import com.lms.iam.service.impl.DeviceManagementServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeviceManagementServiceImplTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ZSetOperations<String, String> zSetOperations;

    @InjectMocks
    private DeviceManagementServiceImpl deviceManagementService;

    @Test
    void registerDevice_EvictsOldestDeviceWhenExceedingLimit() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(zSetOperations.zCard("user:user-1:device")).thenReturn(3L);

        deviceManagementService.registerDevice("user-1", "fp-3");

        verify(zSetOperations).add(eq("user:user-1:device"), eq("fp-3"), anyDouble());
        verify(zSetOperations).removeRange("user:user-1:device", 0, 0);
        verify(redisTemplate).expire("user:user-1:device", DeviceManagementService.DEVICE_EXPIRATION_DAYS, TimeUnit.DAYS);
    }

    @Test
    void revokeDevice_DeletesFromActiveZSetAndAddsToBlacklist() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(zSetOperations.score("user:user-1:blacklist", "fp-1")).thenReturn(null);

        deviceManagementService.revokeDevice("user-1", "fp-1");

        verify(zSetOperations).remove("user:user-1:device", "fp-1");
        verify(zSetOperations).add(eq("user:user-1:blacklist"), eq("fp-1"), anyDouble());
        verify(redisTemplate).expire("user:user-1:blacklist", DeviceManagementService.DEVICE_EXPIRATION_DAYS, TimeUnit.DAYS);
    }

    @Test
    void existsInBlackList_ReturnsTrueWhenRedisZSetHasScore() {
        when(redisTemplate.opsForZSet()).thenReturn(zSetOperations);
        when(zSetOperations.score("user:user-1:blacklist", "fp-1")).thenReturn(123456.0);

        assertTrue(deviceManagementService.existsInBlackList("user-1", "fp-1"));
    }
}
