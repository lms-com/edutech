package com.lms.worker.service;

import com.lms.common.exception.AppException;
import com.lms.worker.dto.message.VideoProcessMessage;
import com.lms.worker.repository.MediaFileRepository;
import io.minio.MinioClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VideoProcessingWorkerTest {

    @Mock
    private MediaFileRepository mediaFileRepository;
    @Mock
    private MinioClient minioClient;
    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private VideoProcessingWorker worker;

    @Test
    void processVideo_ThrowsAppExceptionWhenMediaMissing() {
        VideoProcessMessage message = new VideoProcessMessage("missing-media", "missing.mp4");
        when(mediaFileRepository.findById("missing-media")).thenReturn(Optional.empty());

        assertThrows(AppException.class, () -> worker.processVideo(message));
        verifyNoInteractions(minioClient, rabbitTemplate);
    }
}
