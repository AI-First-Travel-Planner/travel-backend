package com.aitravelplanner.common.api;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

/**
 * Bộ xử lý lỗi chung: mọi exception trong DispatcherServlet đi ra đúng envelope ({@code _conventions.md} §3).
 * Không lộ stack trace, tên class hay câu SQL ra response; chi tiết chỉ ở log kèm correlationId.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse<Void>> handleApi(ApiException ex) {
        ResponseEntity<ApiResponse<Void>> response = respond(ex.code(), ApiError.of(ex.code(), ex.details()));
        if (ex.retryAfterSeconds() == null) {
            return response;
        }
        return ResponseEntity.status(response.getStatusCode())
                .header(org.springframework.http.HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(response.getBody());
    }

    /** Body JSON + Bean Validation ({@code @Valid @RequestBody}) và binding query/form. */
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Void>> handleBind(BindException ex) {
        List<FieldErrorItem> items = ex.getBindingResult().getFieldErrors().stream()
                .map(GlobalExceptionHandler::toItem)
                .toList();
        return respond(ErrorCode.COMMON_VALIDATION_FAILED,
                ApiError.withFieldErrors(ErrorCode.COMMON_VALIDATION_FAILED, items));
    }

    @ExceptionHandler({HandlerMethodValidationException.class, ConstraintViolationException.class})
    public ResponseEntity<ApiResponse<Void>> handleMethodValidation(Exception ex) {
        return respond(ErrorCode.COMMON_VALIDATION_FAILED, ApiError.of(ErrorCode.COMMON_VALIDATION_FAILED));
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMediaTypeNotSupportedException.class,
            HttpRequestMethodNotSupportedException.class,
            // Tệp quá cỡ multipart (đường nhận tệp giả, TASK-070): 400 như kho thật
            org.springframework.web.multipart.MaxUploadSizeExceededException.class
    })
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(Exception ex) {
        return respond(ErrorCode.COMMON_BAD_REQUEST, ApiError.of(ErrorCode.COMMON_BAD_REQUEST));
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception ex) {
        return respond(ErrorCode.COMMON_NOT_FOUND, ApiError.of(ErrorCode.COMMON_NOT_FOUND));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return respond(ErrorCode.COMMON_INTERNAL_ERROR, ApiError.of(ErrorCode.COMMON_INTERNAL_ERROR));
    }

    private static ResponseEntity<ApiResponse<Void>> respond(ErrorCode code, ApiError error) {
        return ResponseEntity.status(code.status()).body(ApiResponse.failure(error));
    }

    private static FieldErrorItem toItem(FieldError fe) {
        return new FieldErrorItem(fe.getField(), ErrorCode.COMMON_VALIDATION_FAILED.name(), fe.getDefaultMessage());
    }
}
