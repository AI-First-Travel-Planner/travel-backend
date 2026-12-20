package com.aitravelplanner.common.idempotency;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Chạy handler {@link Idempotent} tạo tài nguyên trong MỘT giao dịch cùng việc chốt bản ghi idempotency (BUG-003):
 * khoá bản ghi request đang giữ → chạy {@code action} (các {@code tx.execute} bên trong tham gia cùng giao dịch) →
 * ghi {@code completed} + status + body → commit. Tài nguyên đã commit ⇔ bản ghi đã chốt, nên gửi lại cùng key luôn
 * nhận đúng kết quả cũ. Lỗi trong {@code action} ⇒ cả hai rollback, interceptor xử lý như trước (4xx chốt, 5xx xoá).
 *
 * <p>Body lưu là JSON của giá trị trả về, cùng {@link ObjectMapper} mà Spring MVC dùng để ghi response.
 */
@Component
public class IdempotentExecution {

    private final IdempotencyService service;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final IdempotencyFaults faults;

    public IdempotentExecution(IdempotencyService service, TransactionTemplate tx, ObjectMapper json,
                               IdempotencyFaults faults) {
        this.service = service;
        this.tx = tx;
        this.json = json;
        this.faults = faults;
    }

    public <T> T run(HttpStatus status, Supplier<T> action) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        Object record = attrs == null ? null
                : attrs.getAttribute(IdempotencyInterceptor.RECORD_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        Object token = attrs == null ? null
                : attrs.getAttribute(IdempotencyInterceptor.TOKEN_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (!(record instanceof UUID recordId) || !(token instanceof UUID ownerToken)) {
            return action.get(); // không qua interceptor (không có @Idempotent) — giữ hành vi cũ
        }
        faults.beforeLock();
        T result = tx.execute(s -> {
            if (!service.lockOwned(recordId, ownerToken)) {
                throw new ApiException(ErrorCode.COMMON_IDEMPOTENCY_IN_PROGRESS);
            }
            T value = action.get();
            service.completeInTransaction(recordId, ownerToken, status.value(), forStorage(attrs, serialize(value)));
            faults.beforeCommit();
            return value;
        });
        faults.afterCommit();
        return result;
    }

    /**
     * Như {@link #run} nhưng status quyết theo kết quả (vd {@code 201} tạo mới, {@code 200} đã có — TASK-016). Bản ghi
     * idempotency lưu đúng status và body của {@link ResponseEntity} để gửi lại cùng key nhận lại y hệt.
     */
    public <T> ResponseEntity<T> runEntity(Supplier<ResponseEntity<T>> action) {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        Object record = attrs == null ? null
                : attrs.getAttribute(IdempotencyInterceptor.RECORD_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        Object token = attrs == null ? null
                : attrs.getAttribute(IdempotencyInterceptor.TOKEN_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (!(record instanceof UUID recordId) || !(token instanceof UUID ownerToken)) {
            return action.get();
        }
        faults.beforeLock();
        ResponseEntity<T> result = tx.execute(s -> {
            if (!service.lockOwned(recordId, ownerToken)) {
                throw new ApiException(ErrorCode.COMMON_IDEMPOTENCY_IN_PROGRESS);
            }
            ResponseEntity<T> value = action.get();
            service.completeInTransaction(recordId, ownerToken, value.getStatusCode().value(),
                    forStorage(attrs, serialize(value.getBody())));
            faults.beforeCommit();
            return value;
        });
        faults.afterCommit();
        return result;
    }

    private static String forStorage(RequestAttributes attrs, String body) {
        Object codec = attrs.getAttribute(IdempotencyInterceptor.CODEC_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return codec instanceof IdempotentBodyCodec c ? c.forStorage(body) : body;
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("cannot serialize idempotent response", e);
        }
    }
}
