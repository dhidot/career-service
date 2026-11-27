package com.careertrack.career.security;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How access tokens issued by Auth Service are verified (ADR 0001).
 *
 * @param jwkSetUri Auth's JWKS endpoint on the internal network
 *                  (AUTH_JWKS_URI), e.g. http://auth:8081/.well-known/jwks.json
 * @param issuer    expected {@code iss}
 * @param audience  expected {@code aud}
 */
@Validated
@ConfigurationProperties(prefix = "careertrack.access-token")
public record AccessTokenProperties(
        @NotBlank(message = "must be set (provide AUTH_JWKS_URI)")
        @Pattern(regexp = "https?://.+", message = "must be an http(s) URL")
        String jwkSetUri,

        @NotBlank String issuer,

        @NotBlank String audience
) {
}
