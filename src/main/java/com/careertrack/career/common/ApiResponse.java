package com.careertrack.career.common;

/**
 * Same envelope as Auth Service ({@code code}, {@code message}, {@code data}),
 * so the BFF parses every backend the same way.
 */
public record ApiResponse<T>(String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("200", "Success", data);
    }
}
