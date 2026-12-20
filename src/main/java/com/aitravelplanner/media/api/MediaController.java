package com.aitravelplanner.media.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.media.api.dto.MediaResponse;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.Media;
import com.aitravelplanner.media.domain.MediaKind;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** {@code media-api.md} v0.1.1 §2.1–2.4 (TASK-070). Chỉ map request ↔ DTO; luật nằm ở {@link MediaService}. */
@RestController
public class MediaController {

    private final MediaService service;
    private final IdempotentExecution idempotent;

    public MediaController(MediaService service, IdempotentExecution idempotent) {
        this.service = service;
        this.idempotent = idempotent;
    }

    /** §2.1. */
    @PostMapping(ApiPaths.MEDIA_UPLOADS)
    @Idempotent(codec = MediaUploadBodyCodec.class)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<MediaResponse> requestUpload(@CurrentAccount AccountRef account,
                                                    @RequestBody(required = false) JsonNode body) {
        JsonNode b = body == null || !body.isObject() ? null : body;
        List<FieldErrorItem> errors = new ArrayList<>();
        Optional<MediaKind> kind = Optional.ofNullable(text(b, "kind")).flatMap(MediaKind::fromValue);
        if (kind.isEmpty()) {
            errors.add(fieldError("kind"));
        }
        String contentType = text(b, "contentType");
        if (contentType == null) {
            errors.add(fieldError("contentType"));
        }
        JsonNode size = b == null ? null : b.get("sizeBytes");
        if (size == null || !size.isIntegralNumber() || !size.canConvertToLong() || size.asLong() < 1) {
            errors.add(fieldError("sizeBytes"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        return idempotent.run(HttpStatus.CREATED, () -> {
            MediaService.Created c = service.requestUpload(account, kind.get(), contentType, size.asLong());
            return ApiResponse.ok(MediaResponse.from(c.media(), null, null, c.upload()));
        });
    }

    /** §2.2. Đọc kho trước, ngoài giao dịch; ghi trạng thái cùng giao dịch chốt {@code Idempotency-Key}. */
    @PostMapping(ApiPaths.MEDIA_UPLOAD_COMPLETE)
    @Idempotent
    public ApiResponse<MediaResponse> complete(@CurrentAccount AccountRef account, @PathVariable String mediaId) {
        MediaService.Inspected inspected = service.inspectUpload(account, mediaId);
        return idempotent.run(HttpStatus.OK, () -> ApiResponse.ok(view(service.applyInspection(inspected))));
    }

    /** §2.3. */
    @GetMapping(ApiPaths.MEDIA_BY_ID)
    public ApiResponse<MediaResponse> get(@CurrentAccount AccountRef account, @PathVariable String mediaId) {
        return ApiResponse.ok(view(service.get(account, mediaId)));
    }

    /** §2.4. */
    @DeleteMapping(ApiPaths.MEDIA_BY_ID)
    public ApiResponse<MediaResponse.Deleted> delete(@CurrentAccount AccountRef account, @PathVariable String mediaId) {
        return ApiResponse.ok(new MediaResponse.Deleted(service.delete(account, mediaId), true));
    }

    private MediaResponse view(Media m) {
        return MediaResponse.from(m, service.url(m, false), service.url(m, true), null);
    }

    private static String text(JsonNode body, String field) {
        if (body == null || !body.has(field) || !body.get(field).isTextual()) {
            return null;
        }
        return body.get(field).textValue();
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }
}
