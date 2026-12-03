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

/** Private notes on one of the caller's applications. */
@RestController
@RequestMapping("/api/career/applications/{applicationId}/notes")
@RequiredArgsConstructor
@Validated
public class ApplicationNoteController {

    private final ApplicationNoteService service;

    @GetMapping
    public ApiResponse<List<NoteResponse>> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID applicationId) {
        return ApiResponse.ok(toResponses(service.list(user(jwt), applicationId)));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<NoteResponse> add(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @Valid @RequestBody NoteRequests.Create body
    ) {
        return new ApiResponse<>("201", "Created", NoteResponse.from(service.add(user(jwt), applicationId, body)));
    }

    @PutMapping("/{noteId}")
    public ApiResponse<NoteResponse> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @PathVariable UUID noteId,
            @Valid @RequestBody NoteRequests.Update body
    ) {
        return ApiResponse.ok(NoteResponse.from(service.update(user(jwt), applicationId, noteId, body)));
    }

    /** DELETE has no body, so the expected version is a query parameter. */
    @DeleteMapping("/{noteId}")
    public ApiResponse<Void> remove(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID applicationId,
            @PathVariable UUID noteId,
            @RequestParam @PositiveOrZero long version
    ) {
        service.remove(user(jwt), applicationId, noteId, version);
        return new ApiResponse<>("200", "Deleted", null);
    }

    private static List<NoteResponse> toResponses(List<ApplicationNote> notes) {
        return notes.stream().map(NoteResponse::from).toList();
    }

    private static UUID user(Jwt jwt) {
        return CurrentUser.from(jwt).id();
    }
}
