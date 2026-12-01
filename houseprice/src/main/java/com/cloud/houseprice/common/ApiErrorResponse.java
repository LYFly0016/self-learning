package com.cloud.houseprice.common;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 统一错误响应结构。
 *
 * <pre>
 * {
 *   "code": "VALIDATION_ERROR",
 *   "message": "username: 用户名不能为空",
 *   "timestamp": "2026-11-16T16:05:00.123+08:00"
 * }
 * </pre>
 */
public record ApiErrorResponse(
        String code,
        String message,
        String timestamp) {

    public static ApiErrorResponse of(
            ErrorCode errorCode, String message) {

        return new ApiErrorResponse(
                errorCode.name(),
                message,
                OffsetDateTime.now().format(
                        DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        );
    }
}
