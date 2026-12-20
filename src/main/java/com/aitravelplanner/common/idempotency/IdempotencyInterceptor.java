package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.security.AuthenticatedIdentity;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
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
    static final String CODEC_ATTRIBUTE = IdempotencyInterceptor.class.getName() + ".CODEC";
    static final String DO_NOT_STORE_ATTRIBUTE = IdempotencyInterceptor.class.getName() + ".DO_NOT_STORE";

    private final IdempotencyService service;
    private final ObjectMapper objectMapper;
    private final IdempotencyFaults faults;
    private final ApplicationContext context;

    public IdempotencyInterceptor(IdempotencyService service, ObjectMapper objectMapper, IdempotencyFaults faults,
                                  ApplicationContext context) {
        this.service = service;
        this.objectMapper = objectMapper;
        this.faults = faults;
        this.context = context;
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
        IdempotentBodyCodec codec = codec(method.getMethodAnnotation(Idempotent.class));
        IdempotencyService.Decision decision = service.begin(scope(request), request.getMethod(),
                request.getRequestURI(), key, requestHash(request));
        switch (decision.kind()) {
            case PROCEED -> {
                request.setAttribute(RECORD_ATTRIBUTE, decision.recordId());
                request.setAttribute(TOKEN_ATTRIBUTE, decision.ownerToken());
                request.setAttribute(CODEC_ATTRIBUTE, codec);
                return true;
            }
            case REPLAY -> {
                replay(response, decision, codec);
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
        if (ex != null || status >= 500 || request.getAttribute(DO_NOT_STORE_ATTRIBUTE) != null) {
            service.abandon(recordId, ownerToken);
            return;
        }
        ContentCachingResponseWrapper cached = WebUtils.getNativeResponse(response, ContentCachingResponseWrapper.class);
        byte[] body = cached == null ? new byte[0] : cached.getContentAsByteArray();
        String stored = body.length == 0 ? null : new String(body, StandardCharsets.UTF_8);
        if (request.getAttribute(CODEC_ATTRIBUTE) instanceof IdempotentBodyCodec codec) {
            stored = codec.forStorage(stored);
        }
        service.complete(recordId, ownerToken, status, stored);
    }

    /**
     * Handler báo kết quả lỗi sắp trả <b>không</b> được lưu làm kết quả idempotency: bản ghi bị xoá như khi 5xx, gọi lại
     * cùng key chạy lại từ đầu. Chỉ dùng ở chỗ contract ghi rõ ngoại lệ ({@code media-api.md} §2.2 quy tắc 6,
     * {@code 409 MEDIA_UPLOAD_MISSING} — TASK-070). Gọi ngoài request ⇒ không làm gì.
     */
    public static void doNotStoreResult() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            attrs.setAttribute(DO_NOT_STORE_ATTRIBUTE, Boolean.TRUE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    private static void replay(HttpServletResponse response, IdempotencyService.Decision decision,
                               IdempotentBodyCodec codec) throws IOException {
        response.setStatus(decision.status());
        response.setHeader(REPLAYED_HEADER, "true");
        String body = decision.body() == null ? null : codec.forReplay(decision.body());
        if (body != null) {
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        }
    }

    private IdempotentBodyCodec codec(Idempotent annotation) {
        Class<? extends IdempotentBodyCodec> type = annotation.codec();
        return type == IdempotentBodyCodec.Identity.class ? IDENTITY : context.getBean(type);
    }

    private static final IdempotentBodyCodec IDENTITY = new IdempotentBodyCodec.Identity();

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
