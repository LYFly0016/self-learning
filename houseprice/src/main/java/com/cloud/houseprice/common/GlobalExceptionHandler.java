package com.cloud.houseprice.common;

import jakarta.validation.ConstraintViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 全局异常处理器。
 * 所有 Controller / Interceptor 抛出的异常都在这里转换为
 * 统一的 ApiErrorResponse（错误码 + 错误信息 + 时间）。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // ---------------------------------------------------------------
    // 参数校验与请求错误
    // ---------------------------------------------------------------

    /**
     * 请求体字段校验失败（@Valid @RequestBody）。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex) {

        String message = ex.getBindingResult()
                .getAllErrors()
                .stream()
                .map(error -> error instanceof FieldError fieldError
                        ? fieldError.getField() + ": "
                                + fieldError.getDefaultMessage()
                        : error.getDefaultMessage())
                .filter(Objects::nonNull)
                .collect(Collectors.joining("; "));

        return build(ErrorCode.VALIDATION_ERROR, message);
    }

    /**
     * 方法参数校验失败（@RequestParam / @PathVariable 等）。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiErrorResponse> handleHandlerMethodValidation(
            HandlerMethodValidationException ex) {

        String message = ex.getAllErrors()
                .stream()
                .map(error -> error.getDefaultMessage())
                .filter(Objects::nonNull)
                .collect(Collectors.joining("; "));

        return build(ErrorCode.VALIDATION_ERROR, message);
    }

    /**
     * Bean Validation 约束校验失败（@Validated + ConstraintViolation）。
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorResponse> handleConstraintViolation(
            ConstraintViolationException ex) {

        String message = ex.getConstraintViolations()
                .stream()
                .map(violation -> violation.getPropertyPath()
                        + ": " + violation.getMessage())
                .collect(Collectors.joining("; "));

        return build(ErrorCode.VALIDATION_ERROR, message);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(
            MissingServletRequestParameterException ex) {

        return build(
                ErrorCode.BAD_REQUEST,
                "缺少请求参数: " + ex.getParameterName());
    }

    @ExceptionHandler(MissingRequestCookieException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingCookie(
            MissingRequestCookieException ex) {

        return build(
                ErrorCode.BAD_REQUEST,
                "缺少 Cookie: " + ex.getCookieName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiErrorResponse> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex) {

        return build(
                ErrorCode.BAD_REQUEST,
                "参数 " + ex.getName() + " 类型不正确");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleNotReadable(
            HttpMessageNotReadableException ex) {

        return build(
                ErrorCode.BAD_REQUEST,
                "请求体缺失或 JSON 格式错误");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMediaTypeNotSupported(
            HttpMediaTypeNotSupportedException ex) {

        return build(
                ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                "不支持的 Content-Type: " + ex.getContentType());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex) {

        return build(
                ErrorCode.METHOD_NOT_ALLOWED,
                "请求方法不支持: " + ex.getMethod());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResourceFound(
            NoResourceFoundException ex) {

        return build(
                ErrorCode.NOT_FOUND,
                "请求的资源不存在: /" + ex.getResourcePath());
    }

    // ---------------------------------------------------------------
    // 业务异常
    // ---------------------------------------------------------------

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiErrorResponse> handleBusinessException(
            BusinessException ex) {

        log.debug("业务异常: {} - {}",
                ex.getErrorCode(), ex.getMessage());

        return build(ex.getErrorCode(), ex.getMessage());
    }

    /**
     * 兼容 Controller / Interceptor 中抛出的 ResponseStatusException，
     * 保证它们也返回统一结构。
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleResponseStatusException(
            ResponseStatusException ex) {

        ErrorCode errorCode =
                ErrorCode.fromStatus(ex.getStatusCode());

        String message = ex.getReason() != null
                ? ex.getReason()
                : errorCode.getDefaultMessage();

        if (ex.getStatusCode().is5xxServerError()) {
            log.error("ResponseStatusException: {}", message, ex);
        } else {
            log.debug("ResponseStatusException: {}", message);
        }

        return ResponseEntity
                .status(ex.getStatusCode())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiErrorResponse.of(errorCode, message));
    }

    // ---------------------------------------------------------------
    // 系统异常兜底
    // ---------------------------------------------------------------

    /**
     * 未预期的系统异常。
     * 记录完整日志，但只向客户端返回通用错误信息，避免泄漏内部细节。
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleException(
            Exception ex) {

        log.error("未处理的服务端异常", ex);

        return build(ErrorCode.INTERNAL_ERROR, null);
    }

    // ---------------------------------------------------------------
    // 工具方法
    // ---------------------------------------------------------------

    private ResponseEntity<ApiErrorResponse> build(
            ErrorCode errorCode, String message) {

        String finalMessage =
                (message == null || message.isBlank())
                        ? errorCode.getDefaultMessage()
                        : message;

        // 显式指定 Content-Type，避免客户端 Accept 头导致内容协商失败，
        // 从而退回 Spring Boot 默认的 Whitelabel 错误页。
        return ResponseEntity
                .status(errorCode.getHttpStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiErrorResponse.of(
                        errorCode, finalMessage));
    }
}
