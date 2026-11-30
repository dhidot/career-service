package com.careertrack.career.application;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Overview page numbers for the caller. */
@RestController
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService service;

    @GetMapping("/api/career/dashboard")
    public ApiResponse<DashboardResponse> overview(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(service.overview(CurrentUser.from(jwt).id()));
    }
}
