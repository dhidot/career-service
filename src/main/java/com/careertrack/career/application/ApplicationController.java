package com.careertrack.career.application;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.common.PageResponse;
import com.careertrack.career.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Applications of the authenticated user. The owner is always the token's
 * sub; ids of other users' applications behave like missing ones (404).
 */
@RestController
@RequestMapping("/api/career/applications")
@RequiredArgsConstructor
@Validated
public class ApplicationController {

    public static final int MAX_PAGE_SIZE = 100;

    private final ApplicationService service;

    @GetMapping
    public ApiResponse<PageResponse<ApplicationSummary>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "false") boolean archived,
            @RequestParam(required = false) ApplicationStatus status,
            @RequestParam(required = false) @Size(max = 100) String q,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(MAX_PAGE_SIZE) int size
    ) {
        UUID owner = user(jwt);
        PageRequest request = PageRequest.of(page, size, ApplicationService.NEWEST_ACTIVITY);
        var result = service.list(owner, archived, status, q, request);
        var progress = service.progressOf(owner, result.getContent());
        return ApiResponse.ok(PageResponse.of(result, a -> ApplicationSummary.from(a, progress.get(a.getId()))));
    }

    /** Kanban board of active applications (archived ones are excluded). */
    @GetMapping("/board")
    public ApiResponse<BoardResponse> board(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "50") @Min(1) @Max(MAX_PAGE_SIZE) int perColumn
    ) {
        return ApiResponse.ok(service.board(user(jwt), perColumn));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ApplicationDetailResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ApplicationRequests.Create body
    ) {
        return created(service.create(user(jwt), body));
    }

    @GetMapping("/{id}")
    public ApiResponse<ApplicationDetailResponse> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ApiResponse.ok(ApplicationDetailResponse.from(service.get(user(jwt), id)));
    }

    @PutMapping("/{id}")
    public ApiResponse<ApplicationDetailResponse> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationRequests.Update body
    ) {
        return ApiResponse.ok(ApplicationDetailResponse.from(service.update(user(jwt), id, body)));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<ApplicationDetailResponse> changeStatus(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationRequests.ChangeStatus body
    ) {
        return ApiResponse.ok(ApplicationDetailResponse.from(service.changeStatus(user(jwt), id, body)));
    }

    @PostMapping("/{id}/archive")
    public ApiResponse<ApplicationDetailResponse> archive(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationRequests.Archive body
    ) {
        return ApiResponse.ok(ApplicationDetailResponse.from(service.setArchived(user(jwt), id, body)));
    }

    @GetMapping("/{id}/timeline")
    public ApiResponse<List<TimelineEntry>> timeline(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ApiResponse.ok(service.timeline(user(jwt), id).stream().map(TimelineEntry::from).toList());
    }

    private static UUID user(Jwt jwt) {
        return CurrentUser.from(jwt).id();
    }

    private static ApiResponse<ApplicationDetailResponse> created(JobApplication a) {
        return new ApiResponse<>("201", "Created", ApplicationDetailResponse.from(a));
    }
}
