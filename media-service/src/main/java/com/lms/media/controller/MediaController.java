package com.lms.media.controller;

import com.lms.common.dto.response.ApiResponse;
import com.lms.common.swagger.annotation.RequireJwt;
import com.lms.media.client.course.CourseServiceFeignClient;
import com.lms.media.dto.request.GetUploadUrlRequest;
import com.lms.media.dto.response.GetUploadUrlResponse;
import com.lms.media.model.MediaFile;
import com.lms.media.service.MediaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@Tag(name = "Media Controller", description = "APIs for working with video")
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaController {

    private final MediaService mediaService;

    @Value("${media.public-gateway-url:http://localhost:8080}")
    private String publicGatewayUrl;

    @Operation(summary = "Get video presigned upload url")
    @PostMapping("/upload-url")
    @RequireJwt
    public ApiResponse<GetUploadUrlResponse> getUploadUrl (@RequestBody GetUploadUrlRequest request){
        return ApiResponse.success(
                mediaService.requestUploadUrl(request)
        );
    }

    @Operation(summary = "Confirm video")
    @PostMapping("/{mediaId}/confirm")
    @RequireJwt
    public ApiResponse<Void> confirm (@PathVariable("mediaId") String mediaId){
        mediaService.confirmUploadUrl(mediaId);
        return ApiResponse.success(null, "Confirmed successfully!");
    }

    @Operation(summary = "Get media processing status")
    @GetMapping("/{mediaId}/status")
    @RequireJwt
    public ApiResponse<MediaFile> getStatus (@PathVariable("mediaId") String mediaId){
        return ApiResponse.success(mediaService.getMediaFile(mediaId));
    }

    @Operation(summary = "Get view url for internal or feign client")
    @GetMapping("/view-url")
    public ApiResponse<String> getViewUrl (@RequestParam("filePath") String filePath){
        String gatewayBase = publicGatewayUrl.replaceAll("/+$", "");
        String playUrl = filePath.startsWith("http") ? filePath : gatewayBase + "/media-service/api/v1/media/" + filePath + "/view";
        return ApiResponse.success(playUrl);
    }

    @Operation(summary = "Get manifest content", description = "Get manifest content contains paths of .ts files and URL for requesting encryption key in order to decrypt .ts files")
    @GetMapping("/{mediaId}/view")
    @RequireJwt
    public ResponseEntity<String> getVideoManifest (@RequestHeader(name = "X-User-Id") String learnerId, @PathVariable String mediaId){

        String dynamicManifest = mediaService.getVideoManifest(learnerId, mediaId);

        // BẮT BUỘC trả về Content-Type là mpegurl thì trình duyệt mới phát được video
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/vnd.apple.mpegurl")
                .body(dynamicManifest);
    }

    @Operation(summary = "Get ABR variant playlist", description = "Trả về playlist con (vd: 480p.m3u8, 720p.m3u8) đã gắn key giải mã và URL segment")
    @GetMapping("/{mediaId}/playlist/{variant}")
    @RequireJwt
    public ResponseEntity<String> getVariantPlaylist(
            @RequestHeader(name = "X-User-Id") String learnerId,
            @PathVariable("mediaId") String mediaId,
            @PathVariable("variant") String variant,
            @RequestParam("session") String sessionId
    ) {
        String variantManifest = mediaService.getVariantPlaylist(learnerId, mediaId, variant, sessionId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "application/vnd.apple.mpegurl")
                .body(variantManifest);
    }


    @GetMapping("/secure/key/{mediaId}")
    @RequireJwt
    public ResponseEntity<byte[]> getEncryptionKey (
                @RequestHeader("X-User-Id") String learnerId,
                @PathVariable("mediaId") String mediaId,
                @RequestParam("session") String sessionId
    ) {
        byte[] encryptionKey = mediaService.getEncryptionKey(learnerId, mediaId, sessionId);

        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(encryptionKey);
    }
}
