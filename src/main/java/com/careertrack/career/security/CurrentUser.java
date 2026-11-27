package com.careertrack.career.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/**
 * The authenticated user. The id always comes from the verified token,
 * never from the request body or path (ADR 0001, keputusan 4).
 */
public record CurrentUser(UUID id) {

    public static CurrentUser from(Jwt jwt) {
        // Already validated as a UUID by AccessTokenValidators.
        return new CurrentUser(UUID.fromString(jwt.getSubject()));
    }
}
