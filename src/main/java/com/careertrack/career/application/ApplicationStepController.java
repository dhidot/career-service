package com.careertrack.career.application;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Custom steps of one of the caller's applications. */
@RestController
@RequestMapping("/api/career/applications/{applicationId}/steps")
@RequiredArgsConstructor
@Validated
public class ApplicationStepController {

    private final ApplicationStepService service;

    @GetMapping
    public ApiResponse<List<StepResponse>> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID applicationId) {
        return ApiResponse.ok(toResponses(service.list(user(jwt), applicationId)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<StepResponse> add(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @Valid @RequestBody StepRequests.Create body
    ) {
        return new ApiResponse<>("201", "Created", StepResponse.from(service.add(user(jwt), applicationId, body)));
    }

    /** Appends a copy of a step template; returns all steps. */
    @PostMapping("/from-template")
    public ApiResponse<List<StepResponse>> applyTemplate(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @Valid @RequestBody StepTemplateRequests.Apply body
    ) {
        return ApiResponse.ok(toResponses(service.applyTemplate(user(jwt), applicationId, body.templateId())));
    }

    /** Declared before /{stepId} for readability; "order" is not a UUID anyway. */
    @PutMapping("/order")
    public ApiResponse<List<StepResponse>> reorder(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @Valid @RequestBody StepRequests.Reorder body
    ) {
        return ApiResponse.ok(toResponses(service.reorder(user(jwt), applicationId, body)));
    }

    @PutMapping("/{stepId}")
    public ApiResponse<StepResponse> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @PathVariable UUID stepId,
            @Valid @RequestBody StepRequests.Update body
    ) {
        return ApiResponse.ok(StepResponse.from(service.update(user(jwt), applicationId, stepId, body)));
    }

    /** DELETE has no body, so the expected version is a query parameter. */
    @DeleteMapping("/{stepId}")
    public ApiResponse<Void> remove(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @PathVariable UUID stepId,
            @RequestParam @PositiveOrZero long version
    ) {
        service.remove(user(jwt), applicationId, stepId, version);
        return new ApiResponse<>("200", "Deleted", null);
    }

    private static List<StepResponse> toResponses(List<ApplicationStep> steps) {
        return steps.stream().map(StepResponse::from).toList();
    }

    private static UUID user(Jwt jwt) {
        return CurrentUser.from(jwt).id();
    }
}
