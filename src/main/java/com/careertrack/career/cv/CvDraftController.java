package com.careertrack.career.cv;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** The caller's CV builder draft. Like the CV file, whose it is comes from the token. */
@RestController
@RequestMapping("/api/career/cv/draft")
@RequiredArgsConstructor
public class CvDraftController {

    /** Room for spaces and dropped fields around the 64 KB the stored draft may have. */
    static final int MAX_BODY = 2 * CvDraftRules.MAX_BYTES;

    private final CvDraftService service;

    @GetMapping
    public ApiResponse<CvDraftResponse> get(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(service.find(CurrentUser.from(jwt).id()).orElse(null));
    }

    /** Body: {"revision": n, "content": {...}}. Read by hand so a huge body is never held whole. */
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ApiResponse<CvDraftResponse.Saved> save(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request)
            throws IOException {
        if (request.getContentLengthLong() > MAX_BODY) {
            throw CvDraftService.tooLarge();
        }
        var owner = CurrentUser.from(jwt).id();
        service.startSave(owner);
        return ApiResponse.ok(service.save(owner, read(request.getInputStream())));
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8 * 1024];
        int n;
        while ((n = in.read(buffer)) != -1) {
            out.write(buffer, 0, n);
            if (out.size() > MAX_BODY) {
                throw CvDraftService.tooLarge();
            }
        }
        return out.toByteArray();
    }
}
