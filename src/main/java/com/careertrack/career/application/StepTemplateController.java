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

/** Step templates of the authenticated user. */
@RestController
@RequestMapping("/api/career/step-templates")
@RequiredArgsConstructor
@Validated
public class StepTemplateController {

    private final StepTemplateService service;

    @GetMapping
    public ApiResponse<List<StepTemplateResponse>> list(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(service.list(user(jwt)).stream().map(StepTemplateResponse::from).toList());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<StepTemplateResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody StepTemplateRequests.Create body
    ) {
        return new ApiResponse<>("201", "Created", StepTemplateResponse.from(service.create(user(jwt), body)));
    }

    @PutMapping("/{id}")
    public ApiResponse<StepTemplateResponse> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody StepTemplateRequests.Update body
    ) {
        return ApiResponse.ok(StepTemplateResponse.from(service.update(user(jwt), id, body)));
    }

    /** DELETE has no body, so the expected version is a query parameter. */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> remove(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam @PositiveOrZero long version
    ) {
        service.remove(user(jwt), id, version);
        return new ApiResponse<>("200", "Deleted", null);
    }

    private static UUID user(Jwt jwt) {
        return CurrentUser.from(jwt).id();
    }
}
