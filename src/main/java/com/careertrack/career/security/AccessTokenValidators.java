package com.careertrack.career.security;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Claim rules every access token must pass (ADR 0001, "Kontrak access
 * token"). The signature and algorithm (RS256 only) are checked by the
 * decoder before these run.
 */
public final class AccessTokenValidators {

    /** Same tolerance as Auth Service. */
    public static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

    private static final String INVALID_TOKEN = "invalid_token";

    private AccessTokenValidators() {
    }

    public static OAuth2TokenValidator<Jwt> forProperties(AccessTokenProperties properties) {
        return new DelegatingOAuth2TokenValidator<>(List.of(
                new JwtTimestampValidator(CLOCK_SKEW),
                new JwtIssuerValidator(properties.issuer()),
                audience(properties.audience()),
                accessTokenType(),
                uuidSubject()
        ));
    }

    static OAuth2TokenValidator<Jwt> audience(String expected) {
        return jwt -> jwt.getAudience() != null && jwt.getAudience().contains(expected)
                ? OAuth2TokenValidatorResult.success()
                : failure("Unexpected audience");
    }

    /** A refresh token must never be usable as an access token. */
    static OAuth2TokenValidator<Jwt> accessTokenType() {
        return jwt -> "ACCESS".equals(jwt.getClaimAsString("type"))
                ? OAuth2TokenValidatorResult.success()
                : failure("Not an access token");
    }

    /** The subject is the owner of every record; it must be a user UUID. */
    static OAuth2TokenValidator<Jwt> uuidSubject() {
        return jwt -> {
            String subject = jwt.getSubject();
            if (subject == null || subject.length() != 36) {
                return failure("Subject must be a user id");
            }
            try {
                UUID.fromString(subject);
                return OAuth2TokenValidatorResult.success();
            } catch (IllegalArgumentException e) {
                return failure("Subject must be a user id");
            }
        };
    }

    private static OAuth2TokenValidatorResult failure(String description) {
        return OAuth2TokenValidatorResult.failure(new OAuth2Error(INVALID_TOKEN, description, null));
    }
}
