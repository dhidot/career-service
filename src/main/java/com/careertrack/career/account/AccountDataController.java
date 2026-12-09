package com.careertrack.career.account;

import com.careertrack.career.common.ApiResponse;
import com.careertrack.career.security.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The caller's own data. Whose data it is always comes from the token.
 *
 * <p>Account deletion is started by Auth Service, which checks the password
 * first and then calls DELETE here with the user's own access token.
 */
@RestController
@RequestMapping("/api/career/account")
public class AccountDataController {

    private final AccountDataService service;
    private final JsonMapper json;

    AccountDataController(AccountDataService service, JsonMapper json) {
        this.service = service;
        this.json = json;
    }

    @GetMapping("/export")
    public ApiResponse<JsonNode> export(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(json.readTree(service.export(CurrentUser.from(jwt).id())));
    }

    @DeleteMapping
    public ApiResponse<Void> deleteAll(@AuthenticationPrincipal Jwt jwt) {
        service.deleteAll(CurrentUser.from(jwt).id());
        return ApiResponse.ok(null);
    }
}
