package com.lms.media.service;

import com.lms.common.exception.AppException;
import com.lms.media.client.course.CourseServiceFeignClient;
import com.lms.media.model.MediaFile;
import com.lms.media.model.MediaStatus;
import com.lms.media.repository.MediaFileRepository;
import com.lms.media.service.impl.MediaServiceImpl;
import io.minio.GetObjectResponse;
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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaServiceManifestTest {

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

    private MediaFile sampleMedia;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(mediaService, "publicGatewayUrl", "https://api.edutech.vn/");
        ReflectionTestUtils.setField(mediaService, "cdnBaseUrl", "");
        sampleMedia = new MediaFile();
        sampleMedia.setId("media-1");
        sampleMedia.setCreatedBy("instructor-1");
        sampleMedia.setStatus(MediaStatus.COMPLETED);
        sampleMedia.setHlsManifestUrl("hls/media-1/master.m3u8");
    }

    private GetObjectResponse mockResponse(String objectName, String content) {
        return new GetObjectResponse(
                null,
                "lms-media-bucket",
                null,
                objectName,
                new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8))
        );
    }

    @Test
    void getVideoManifest_rewritesAbrMasterPlaylistChildUrls() throws Exception {
        String masterM3u8 = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1050000\n480p.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2400000\n720p.m3u8\n";
        when(mediaFileRepository.findById("media-1")).thenReturn(Optional.of(sampleMedia));
        when(courseServiceFeignClient.isEnrolled("learner-1", "media-1")).thenReturn(true);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(minioService.getFile("hls/media-1/master.m3u8"))
                .thenReturn(mockResponse("hls/media-1/master.m3u8", masterM3u8));

        String result = mediaService.getVideoManifest("learner-1", "media-1");

        assertTrue(result.contains("https://api.edutech.vn/media-service/api/v1/media/media-1/playlist/480p.m3u8?session="));
        assertTrue(result.contains("https://api.edutech.vn/media-service/api/v1/media/media-1/playlist/720p.m3u8?session="));
        verify(valueOperations).set(startsWith("media_session:"), eq("learner-1"), eq(10L), eq(TimeUnit.MINUTES));
    }

    @Test
    void getVariantPlaylist_usesCdnBaseUrlWhenConfigured() throws Exception {
        ReflectionTestUtils.setField(mediaService, "cdnBaseUrl", "https://cdn.edutech.vn/");
        String variantM3u8 = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"dummy\"\n#EXTINF:4.0,\n720p_0000.ts\n";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("media_session:sess-1")).thenReturn("learner-1");
        when(mediaFileRepository.findById("media-1")).thenReturn(Optional.of(sampleMedia));
        when(minioService.getFile("hls/media-1/720p.m3u8"))
                .thenReturn(mockResponse("hls/media-1/720p.m3u8", variantM3u8));

        String result = mediaService.getVariantPlaylist("learner-1", "media-1", "720p.m3u8", "sess-1");

        assertTrue(result.contains("URI=\"https://api.edutech.vn/media-service/api/v1/media/secure/key/media-1?session=sess-1\""));
        assertTrue(result.contains("https://cdn.edutech.vn/hls/media-1/720p_0000.ts"));
        verify(minioService, never()).generatePresignedGetUrl(anyString(), anyInt(), any());
    }

    @Test
    void getVariantPlaylist_fallsBackToMinioPresignedUrlWhenNoCdn() throws Exception {
        String variantM3u8 = "#EXTM3U\n#EXTINF:4.0,\n480p_0000.ts\n";
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("media_session:sess-1")).thenReturn("learner-1");
        when(mediaFileRepository.findById("media-1")).thenReturn(Optional.of(sampleMedia));
        when(minioService.getFile("hls/media-1/480p.m3u8"))
                .thenReturn(mockResponse("hls/media-1/480p.m3u8", variantM3u8));
        when(minioService.generatePresignedGetUrl("hls/media-1/480p_0000.ts", 10, TimeUnit.MINUTES))
                .thenReturn("http://localhost:9000/signed-480p_0000.ts");

        String result = mediaService.getVariantPlaylist("learner-1", "media-1", "480p.m3u8", "sess-1");

        assertTrue(result.contains("http://localhost:9000/signed-480p_0000.ts"));
    }

    @Test
    void getVariantPlaylist_rejectsPathTraversalVariantName() {
        assertThrows(AppException.class, () ->
                mediaService.getVariantPlaylist("learner-1", "media-1", "../secret.m3u8", "sess-1"));
    }
}
