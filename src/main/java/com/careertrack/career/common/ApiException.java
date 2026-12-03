package com.careertrack.career.common;

import org.springframework.http.HttpStatus;

/** Business errors with a fixed status and a client-safe message. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }

    /** Missing or owned by someone else: indistinguishable on purpose. */
    public static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Application not found");
    }

    public static ApiException stepNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Step not found");
    }

    public static ApiException noteNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Note not found");
    }

    public static ApiException templateNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Template not found");
    }

    public static ApiException staleTemplate() {
        return new ApiException(HttpStatus.CONFLICT,
                "This template was changed elsewhere. Reload and try again.");
    }

    public static ApiException staleVersion() {
        return new ApiException(HttpStatus.CONFLICT,
                "This application was changed elsewhere. Reload and try again.");
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }
}
