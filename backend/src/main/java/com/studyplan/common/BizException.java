package com.studyplan.common;

import org.springframework.http.HttpStatus;

import lombok.Getter;

/** 业务异常：由 GlobalExceptionHandler 转成对应的 HTTP 状态码与 ApiResponse。 */
@Getter
public class BizException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final transient Object data;

    public BizException(HttpStatus status, String code, String message, Object data) {
        super(message);
        this.status = status;
        this.code = code;
        this.data = data;
    }

    public BizException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public static BizException badRequest(String message) {
        return new BizException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", message);
    }

    public static BizException unauthorized(String message) {
        return new BizException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", message);
    }

    /** 越权与不存在返回同一结果，不泄露资源是否存在（安全测试 S7） */
    public static BizException forbidden() {
        return new BizException(HttpStatus.FORBIDDEN, "FORBIDDEN", "资源不存在或无权访问");
    }

    public static BizException conflict(String code, String message, Object data) {
        return new BizException(HttpStatus.CONFLICT, code, message, data);
    }
}
