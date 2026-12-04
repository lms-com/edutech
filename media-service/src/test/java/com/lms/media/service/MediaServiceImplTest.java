package com.lms.media.service;

import com.lms.common.exception.AppException;
import com.lms.media.client.course.CourseServiceFeignClient;
import com.lms.media.dto.request.GetUploadUrlRequest;
import com.lms.media.dto.response.GetUploadUrlResponse;
import com.lms.media.model.MediaFile;
import com.lms.media.model.MediaStatus;
import com.lms.media.repository.MediaFileRepository;
import com.lms.media.service.impl.MediaServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaServiceImplTest {

    @Mock
    private MinioService minioService;
    @Mock
    private MediaFileRepository mediaFileRepository;
    @Mock
    private RabbitTemplate rabbitTemplate;
    @Mock
    private CourseServiceFeignClient courseServiceFeignClient;
    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    @InjectMocks
    private MediaServiceImpl mediaService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(mediaService, "bucketName", "lms-media-bucket");
    }

    @Test
    void requestUploadUrl_PersistsPendingFileAndReturnsPresignedUrl() {
        GetUploadUrlRequest request = new GetUploadUrlRequest();
        request.setOriginalFileName("lecture.mp4");
        request.setContentType("video/mp4");
        request.setFileSize(1024L);

        when(minioService.generatePresignedUploadUrl(anyString())).thenReturn("http://minio.local/upload");

        GetUploadUrlResponse response = mediaService.requestUploadUrl(request);

        assertNotNull(response.getMediaId());
        assertEquals("http://minio.local/upload", response.getUploadUrl());
        verify(mediaFileRepository).save(any(MediaFile.class));
    }

    @Test
    void getEncryptionKey_KeepsSessionForAbrAndReturnsDecodedKey() {
        byte[] rawKey = "0123456789abcdef".getBytes();
        String encoded = Base64.getEncoder().encodeToString(rawKey);

        MediaFile mediaFile = MediaFile.builder()
                .id("media-1")
                .storedFileName("media-1.mp4")
                .status(MediaStatus.COMPLETED)
                .encryptionKey(encoded)
                .build();

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("media_session:sess-1")).thenReturn("learner-1");
        when(mediaFileRepository.findById("media-1")).thenReturn(Optional.of(mediaFile));

        byte[] result = mediaService.getEncryptionKey("learner-1", "media-1", "sess-1");

        assertArrayEquals(rawKey, result);
        verify(redisTemplate, never()).delete("media_session:sess-1");
    }

    @Test
    void getEncryptionKey_RejectsMismatchedUserSession() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("media_session:sess-1")).thenReturn("another-user");

        assertThrows(AppException.class, () ->
                mediaService.getEncryptionKey("attacker-1", "media-1", "sess-1"));
        verify(mediaFileRepository, never()).findById(any());
    }
}
