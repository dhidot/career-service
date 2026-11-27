package com.careertrack.career.application;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.common.PageResponse;
import com.careertrack.career.security.CurrentUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/career/applications")
@RequiredArgsConstructor
@Validated
public class ApplicationController {

    public static final int MAX_PAGE_SIZE = 100;

    private final JobApplicationRepository repository;

    /**
     * The caller's applications, newest activity first. Active by
     * default; {@code archived=true} lists the archive instead.
     */
    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<PageResponse<ApplicationSummary>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size
    ) {
        CurrentUser user = CurrentUser.from(jwt);
        PageRequest request = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "updatedAt"));

        var result = archived
                ? repository.findByOwnerUserIdAndArchivedAtIsNotNull(user.id(), request)
                : repository.findByOwnerUserIdAndArchivedAtIsNull(user.id(), request);

        return ApiResponse.ok(PageResponse.of(result, ApplicationSummary::from));
    }
}
