package com.careertrack.career.application;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Scheduled steps of the caller in a date range. */
@RestController
@RequiredArgsConstructor
public class CalendarController {

    private final CalendarService service;

    @GetMapping("/api/career/calendar")
    public ApiResponse<CalendarResponse> calendar(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam Instant from,
            @RequestParam Instant until
    ) {
        return ApiResponse.ok(service.between(CurrentUser.from(jwt).id(), from, until));
    }
}
