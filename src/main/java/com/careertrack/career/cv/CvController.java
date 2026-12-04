package com.careertrack.career.cv;

import com.careertrack.career.common.ApiException;
import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Semaphore;

/**
 * The caller's CV. The path holds no file id: whose file it is always comes
 * from the token, so there is nothing to guess.
 */
@RestController
@RequestMapping("/api/career/cv")
@RequiredArgsConstructor
public class CvController {

    /** Files are held in memory; at most this many at once (192 MB heap). */
    private static final int MAX_PARALLEL = 4;
    private static final Duration READ_LIMIT = Duration.ofSeconds(15);

    private final CvService service;
    private final Semaphore slots = new Semaphore(MAX_PARALLEL);

    @GetMapping
    public ApiResponse<CvResponse> get(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(service.find(user(jwt)).orElse(null));
    }

    /** Body: the PDF itself. X-File-Name: percent-encoded original name. */
    @PutMapping(path = "/file", consumes = MediaType.APPLICATION_PDF_VALUE)
    public ApiResponse<CvResponse> upload(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "X-File-Name", required = false) String fileName,
            HttpServletRequest request
    ) throws IOException {
        if (request.getContentLengthLong() > CvRules.MAX_BYTES) {
            throw CvService.tooLarge();
        }
        takeSlot();
        try {
            service.startUpload(user(jwt));
            return ApiResponse.ok(service.upload(user(jwt), decode(fileName), read(request.getInputStream())));
        } finally {
            slots.release();
        }
    }

    /**
     * Always a download, never shown inside our own site. Written here, while
     * the slot is held, so slow readers cannot pile up files in memory.
     */
    @GetMapping("/file")
    public void download(@AuthenticationPrincipal Jwt jwt, HttpServletResponse response) throws IOException {
        takeSlot();
        try {
            CvService.Download file = service.download(user(jwt));
            response.setContentType(MediaType.APPLICATION_PDF_VALUE);
            response.setContentLength(file.content().length);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                    .filename(file.fileName(), StandardCharsets.UTF_8).build().toString());
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.getOutputStream().write(file.content());
            response.flushBuffer();
        } finally {
            slots.release();
        }
    }

    @DeleteMapping
    public ApiResponse<Void> remove(@AuthenticationPrincipal Jwt jwt, @RequestParam UUID id) {
        service.remove(user(jwt), id);
        return new ApiResponse<>("200", "Deleted", null);
    }

    private void takeSlot() {
        if (!slots.tryAcquire()) {
            throw CvService.unavailable("The service is busy. Please try again in a moment.");
        }
    }

    /** Stops at the size limit, and does not let a slow sender keep a slot. */
    private static byte[] read(InputStream in) throws IOException {
        long deadline = System.nanoTime() + READ_LIMIT.toNanos();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            if (out.size() > CvRules.MAX_BYTES) {
                throw CvService.tooLarge();
            }
            if (System.nanoTime() > deadline) {
                throw ApiException.badRequest("The upload was too slow. Please try again.");
            }
        }
        return out.toByteArray();
    }

    private static String decode(String name) {
        if (name == null || name.length() > 2000) {
            return "";
        }
        try {
            // URLDecoder turns '+' into a space; encodeURIComponent never sends a bare '+'.
            return URLDecoder.decode(name, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    private static UUID user(Jwt jwt) {
        return CurrentUser.from(jwt).id();
    }
}
