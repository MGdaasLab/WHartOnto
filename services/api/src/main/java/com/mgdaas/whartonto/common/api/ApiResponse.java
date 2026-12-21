package com.mgdaas.whartonto.common.api;

import java.time.LocalDateTime;

public record ApiResponse<T>(
        boolean success,
        T data,
        String errorCode,
        String message,
        LocalDateTime timestamp
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null, LocalDateTime.now());
    }

    public static <T> ApiResponse<T> error(String errorCode, String message) {
        return new ApiResponse<>(false, null, errorCode, message, LocalDateTime.now());
    }
}
