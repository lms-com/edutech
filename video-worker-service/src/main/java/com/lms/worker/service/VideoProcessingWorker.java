package com.lms.worker.service;

import com.lms.common.exception.AppException;
import com.lms.worker.config.RabbitMQConfig;
import com.lms.worker.dto.message.VideoCompletedMessage;
import com.lms.worker.dto.message.VideoProcessMessage;
import com.lms.worker.exception.VideoWorkerErrorCode;
import com.lms.worker.model.MediaFile;
import com.lms.worker.model.MediaStatus;
import com.lms.worker.repository.MediaFileRepository;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import io.minio.UploadObjectArgs;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;

import static com.lms.worker.config.RabbitMQConfig.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class VideoProcessingWorker {

    private final MediaFileRepository mediaFileRepository;
    private final MinioClient minioClient;
    private final RabbitTemplate rabbitTemplate;

    @Value("${minio.bucket-name}")
    private String bucketName;

    @Value("${hls.segment-duration-seconds:4}")
    private int hlsSegmentSeconds;

    @Value("${hls.abr-enabled:true}")
    private boolean abrEnabled;

    @RabbitListener(queues = RabbitMQConfig.VIDEO_PROCESSING_QUEUE)
    public void processVideo (VideoProcessMessage message) {

        // Lay MediaFile tu mediaId trong message
        String mediaId = message.getMediaId();

        MediaFile mediaFile = mediaFileRepository.findById(mediaId)
                .orElseThrow(() -> new AppException(VideoWorkerErrorCode.FILE_NOT_FOUND,
                        "Could not find media file with id " + mediaId));

        // Tao thu muc tam luu file input va thu muc luu cac file da xu li
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("worker_processing_" + mediaId);
            // Duong dan den file input tai ve tu Minio
            Path inputFilePath = tempDir.resolve(message.getStoredFileName());
            // Tao duong dan cho thu muc moi chua cac file da xu li
            Path outputDirPath = tempDir.resolve("hls_" + mediaId);
            // Tien hanh tao thu muc moi
            Files.createDirectories(outputDirPath);


            log.info("⏳ [WORKER] Downloading original file {} (mediaId: {})...", message.getStoredFileName(), mediaId);
            minioClient.getObject(
                    GetObjectArgs.builder()
                            .bucket(bucketName)
                            .object(message.getStoredFileName())
                            .build()
            ).transferTo(Files.newOutputStream(inputFilePath));

            // Chuan bi Key de ma hoa cac file .ts
            log.info("⏳ [WORKER] Đang sinh khóa AES-128 ngẫu nhiên...");
            byte[] aes = new byte[16];
            new SecureRandom().nextBytes(aes);
            // Chuyen aes thanh String de luu trong db
            String base64Key = Base64.getEncoder().encodeToString(aes);

            // Tao file enc.key de FFmpeg doc
            Path keyFilePath = tempDir.resolve("enc.key");
            Files.write( keyFilePath, aes);

            // Tao file enc.infokey chua duong dan cua file enc.key
            Path keyInfoFilePath = tempDir.resolve("enc.infokey");
            String infoContent =
                    "dummy_url_tam_thoi\n"
                            + keyFilePath.toAbsolutePath().toString();
            Files.writeString( keyInfoFilePath, infoContent);

            int segSeconds = Math.max(2, hlsSegmentSeconds);
            String manifestFileName = "index.m3u8";
            boolean processed = false;

            // Bước 1: Nếu bật ABR -> sinh đa chất lượng (480p + 720p) tuần tự để giữ RAM ổn định
            if (abrEnabled) {
                log.info("⏳ [WORKER] Bẻ chunk HLS ABR (480p & 720p, {}s/đoạn) và mã hóa AES-128...", segSeconds);
                int code480 = runAbrVariant(inputFilePath, outputDirPath, keyInfoFilePath, "480p", 480, "900k", "1000k", "1800k", "96k", segSeconds);
                int code720 = (code480 == 0)
                        ? runAbrVariant(inputFilePath, outputDirPath, keyInfoFilePath, "720p", 720, "2200k", "2500k", "4400k", "128k", segSeconds)
                        : -1;
                if (code480 == 0 && code720 == 0) {
                    String masterContent = String.join("\n",
                            "#EXTM3U",
                            "#EXT-X-VERSION:3",
                            "#EXT-X-STREAM-INF:BANDWIDTH=1050000,RESOLUTION=854x480",
                            "480p.m3u8",
                            "#EXT-X-STREAM-INF:BANDWIDTH=2400000,RESOLUTION=1280x720",
                            "720p.m3u8",
                            ""
                    );
                    Files.writeString(outputDirPath.resolve("master.m3u8"), masterContent);
                    manifestFileName = "master.m3u8";
                    processed = true;
                } else {
                    log.warn("⚠️ Transcode ABR thất bại (480p={}, 720p={}). Chuyển sang fallback 1 luồng ({}s/đoạn)...", code480, code720, segSeconds);
                    clearDirectoryContents(outputDirPath.toFile());
                }
            }

            // Bước 2: Single-bitrate (khi tắt ABR hoặc ABR fallback) — ưu tiên Stream Copy siêu nhanh
            if (!processed) {
                Path outputM3u8Path = outputDirPath.resolve("index.m3u8");
                log.info("⏳ [WORKER] Bẻ chunk HLS ({}s/đoạn) và mã hóa AES-128 bằng Stream Copy (-c:v copy -c:a copy)...", segSeconds);
                int exitCode = runFfmpeg(
                        "ffmpeg",
                        "-y",
                        "-i", inputFilePath.toString(),
                        "-c:v", "copy",
                        "-c:a", "copy",
                        "-start_number", "0",
                        "-hls_time", String.valueOf(segSeconds),
                        "-hls_flags", "independent_segments",
                        "-hls_list_size", "0",
                        "-hls_key_info_file", keyInfoFilePath.toString(),
                        "-f", "hls",
                        outputM3u8Path.toString()
                );

                // Bước 3: Fallback sang encode libx264 giới hạn 2 thread nếu codec gốc không tương thích MPEG-TS
                if (exitCode != 0) {
                    log.warn("⚠️ Stream copy không thành công (exitCode: {}). Encode lại có kiểm soát bộ nhớ (-threads 2)...", exitCode);
                    clearDirectoryContents(outputDirPath.toFile());
                    exitCode = runFfmpeg(
                            "ffmpeg",
                            "-y",
                            "-threads", "2",
                            "-i", inputFilePath.toString(),
                            "-c:v", "libx264",
                            "-preset", "veryfast",
                            "-crf", "23",
                            "-threads", "2",
                            "-c:a", "aac",
                            "-b:a", "128k",
                            "-start_number", "0",
                            "-hls_time", String.valueOf(segSeconds),
                            "-hls_flags", "independent_segments",
                            "-hls_list_size", "0",
                            "-hls_key_info_file", keyInfoFilePath.toString(),
                            "-f", "hls",
                            outputM3u8Path.toString()
                    );
                }

                if (exitCode != 0) {
                    throw new AppException(VideoWorkerErrorCode.FAILED_PROCESSING_FILE,
                            "Could not process file. Exit code: " + exitCode);
                }
            }

            // upload may cai HLS nguoc len Minio lai
            log.info("⏳ [WORKER] Uploading HLS files to MinIO...");
            String minioHlsBasePath = "hls/" + mediaId + "/";
            File[] files = outputDirPath.toFile().listFiles();
            if (files != null) {
                for (File file : files) {
                    minioClient.uploadObject(
                            UploadObjectArgs.builder()
                                    .bucket(bucketName)
                                    .object(minioHlsBasePath + file.getName())
                                    .filename(file.getAbsolutePath())
                                    .build()
                    );
                }
            }

            // Cap nhat DB
            mediaFile.setStatus(MediaStatus.COMPLETED);
            mediaFile.setEncryptionKey(base64Key);
            mediaFile.setHlsManifestUrl(minioHlsBasePath + manifestFileName);
            mediaFileRepository.save(mediaFile);

            log.info("✅ [WORKER] Completed! HLS Link: {}", mediaFile.getHlsManifestUrl());

            // Gui message thong bao Video was processed completedly len RabbitMQ
            VideoCompletedMessage videoCompletedMessage =
                    new VideoCompletedMessage(mediaId);
            rabbitTemplate.convertAndSend(
                    MEDIA_EXCHANGE,
                    VIDEO_COMPLETED_ROUTING_KEY,
                    videoCompletedMessage
            );
            log.info("✅ [WORKER] VIDEO COMPLETED MESSAGE WAS SENT: {}", mediaId);

            // Xoa file video mp4 goc trong minio
            minioClient.removeObject(
                    RemoveObjectArgs.builder()
                            .bucket(bucketName)
                            .object(message.getStoredFileName())
                            .build()
            );
            log.info("✅ [WORKER] ORIGINAL VIDEO {} WAS DELETED: ", mediaFile.getStoredFileName());

        } catch (Exception e) {
            log.error("❌ [WORKER] Failed: {}", e.getMessage());
            mediaFile.setStatus(MediaStatus.FAILED);
            mediaFileRepository.save(mediaFile);
        } finally {
            // kiem tra de tranh loi NullPointerException
            if (tempDir != null) {
                deleteDirectory(tempDir.toFile());
            }
        }
    }



    private int runAbrVariant(
            Path inputFilePath,
            Path outputDirPath,
            Path keyInfoFilePath,
            String label,
            int targetHeight,
            String videoBitrate,
            String maxRate,
            String bufSize,
            String audioBitrate,
            int segSeconds
    ) throws Exception {
        Path playlistPath = outputDirPath.resolve(label + ".m3u8");
        Path segmentPattern = outputDirPath.resolve(label + "_%04d.ts");
        return runFfmpeg(
                "ffmpeg",
                "-y",
                "-threads", "2",
                "-i", inputFilePath.toString(),
                "-vf", "scale=-2:" + targetHeight,
                "-c:v", "libx264",
                "-preset", "veryfast",
                "-profile:v", "main",
                "-b:v", videoBitrate,
                "-maxrate", maxRate,
                "-bufsize", bufSize,
                "-sc_threshold", "0",
                "-g", "48",
                "-keyint_min", "48",
                "-threads", "2",
                "-c:a", "aac",
                "-b:a", audioBitrate,
                "-start_number", "0",
                "-hls_time", String.valueOf(segSeconds),
                "-hls_flags", "independent_segments",
                "-hls_list_size", "0",
                "-hls_segment_filename", segmentPattern.toString(),
                "-hls_key_info_file", keyInfoFilePath.toString(),
                "-f", "hls",
                playlistPath.toString()
        );
    }

    private int runFfmpeg(String... command) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.redirectErrorStream(true);
        pb.inheritIO();
        Process process = pb.start();
        return process.waitFor();
    }

    private void clearDirectoryContents(File dir) {
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteDirectory(child);
            }
        }
    }

    private void deleteDirectory (File directoryToBeDeleted) {
        File[] allContents = directoryToBeDeleted.listFiles();
        if (allContents != null) {
            for (File file : allContents) {
                deleteDirectory(file);
            }
        }
        directoryToBeDeleted.delete();
    }
}
