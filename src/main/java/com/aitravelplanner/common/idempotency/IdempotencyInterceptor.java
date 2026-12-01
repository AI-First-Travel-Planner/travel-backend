package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * Áp R-BE-02 cho handler có {@link Idempotent}. Lỗi ném ra ở đây đi qua bộ xử lý chung ⇒ đúng envelope.
 * Phạm vi khoá: {@code sub:<firebase uid>} khi đã đăng nhập, ngược lại {@code ip:<địa chỉ>}.
 */
@Component
public class IdempotencyInterceptor implements HandlerInterceptor {

    public static final String HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    static final int MAX_KEY_LENGTH = 64;
    static final String RECORD_ATTRIBUTE = IdempotencyInterceptor.class.getName() + ".RECORD";
    static final String TOKEN_ATTRIBUTE = IdempotencyInterceptor.class.getName() + ".TOKEN";

    private final IdempotencyService service;
    private final ObjectMapper objectMapper;
    private final IdempotencyFaults faults;

    public IdempotencyInterceptor(IdempotencyService service, ObjectMapper objectMapper, IdempotencyFaults faults) {
        this.service = service;
        this.objectMapper = objectMapper;
        this.faults = faults;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Idempotent.class)) {
            return true;
        }
        String key = request.getHeader(HEADER);
        if (key == null || key.isBlank()) {
            throw new ApiException(ErrorCode.COMMON_IDEMPOTENCY_KEY_REQUIRED);
        }
        if (key.length() > MAX_KEY_LENGTH) {
            throw new ApiException(ErrorCode.COMMON_BAD_REQUEST);
        }
        IdempotencyService.Decision decision = service.begin(scope(request), request.getMethod(),
                request.getRequestURI(), key, requestHash(request));
        switch (decision.kind()) {
            case PROCEED -> {
                request.setAttribute(RECORD_ATTRIBUTE, decision.recordId());
                request.setAttribute(TOKEN_ATTRIBUTE, decision.ownerToken());
                return true;
            }
            case REPLAY -> {
                replay(response, decision);
                return false;
            }
            case IN_PROGRESS -> throw new ApiException(ErrorCode.COMMON_IDEMPOTENCY_IN_PROGRESS);
            default -> throw new ApiException(ErrorCode.COMMON_IDEMPOTENCY_KEY_MISMATCH);
        }
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                Exception ex) {
        if (!(request.getAttribute(RECORD_ATTRIBUTE) instanceof UUID recordId)
                || !(request.getAttribute(TOKEN_ATTRIBUTE) instanceof UUID ownerToken)) {
            return;
        }
        if (faults.consumeSuppressCleanup()) {
            return; // test mô phỏng tiến trình chết: không chốt, không xoá (BUG-003)
        }
        int status = response.getStatus();
        if (ex != null || status >= 500) {
            service.abandon(recordId, ownerToken);
            return;
        }
        ContentCachingResponseWrapper cached = WebUtils.getNativeResponse(response, ContentCachingResponseWrapper.class);
        byte[] body = cached == null ? new byte[0] : cached.getContentAsByteArray();
        service.complete(recordId, ownerToken, status, body.length == 0 ? null : new String(body, StandardCharsets.UTF_8));
    }

    private static void replay(HttpServletResponse response, IdempotencyService.Decision decision) throws IOException {
        response.setStatus(decision.status());
        response.setHeader(REPLAYED_HEADER, "true");
        if (decision.body() != null) {
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getOutputStream().write(decision.body().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String scope(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthenticatedIdentity identity) {
            return IdempotencyService.subjectScope(identity.subject());
        }
        return "ip:" + request.getRemoteAddr();
    }

    /** SHA-256 của body đã chuẩn hoá khoảng trắng (JSON) — cùng nội dung gửi lại thì cùng băm. */
    private String requestHash(HttpServletRequest request) {
        CachedBodyHttpServletRequest cached = WebUtils.getNativeRequest(request, CachedBodyHttpServletRequest.class);
        byte[] raw = cached == null ? new byte[0] : cached.body();
        String normalized;
        try {
            normalized = raw.length == 0 ? "" : objectMapper.readTree(raw).toString();
        } catch (IOException notJson) {
            normalized = new String(raw, StandardCharsets.UTF_8);
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
