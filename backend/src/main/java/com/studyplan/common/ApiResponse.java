package com.studyplan.common;

/**
 * 统一响应体。HTTP 状态码表达成败类别（200 / 400 / 401 / 403 / 409 ...），
 * code 给前端做分支判断（如 INSUFFICIENT_QUESTIONS），message 可直接展示给用户。
 */
public record ApiResponse<T>(String code, String message, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>("OK", "成功", data);
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>("OK", "成功", null);
    }

    public static <T> ApiResponse<T> error(String code, String message, T data) {
        return new ApiResponse<>(code, message, data);
    }
}
