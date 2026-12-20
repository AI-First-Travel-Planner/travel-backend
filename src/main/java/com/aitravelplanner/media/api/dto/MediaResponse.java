package com.aitravelplanner.media.api.dto;

import com.aitravelplanner.integrations.media.SignedUpload;
import com.aitravelplanner.media.domain.Media;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * {@code MediaObject} ({@code media-api.md} v0.1.1 §3.1). {@code upload} chỉ có ở §2.1; {@code url}, {@code thumbUrl}
 * chỉ khi {@code ready}. Không ghi log đối tượng này (chữ ký, URL ký).
 */
public record MediaResponse(UUID mediaId, String kind, String status, String moderation, String rejectionReason,
                            String failureReason, String contentType, long sizeBytes, Integer width, Integer height,
                            String url, String thumbUrl, Instant createdAt, Instant readyAt,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Upload upload) {

    /** {@code Upload} §3.2. */
    public record Upload(String url, String method, String fileField, Map<String, String> fields, Instant expiresAt) {

        @Override
        public String toString() {
            return "Upload[url=" + url + ", fields=<redacted>]";
        }
    }

    public static MediaResponse from(Media m, String url, String thumbUrl, SignedUpload upload) {
        return new MediaResponse(m.id(), m.kind().value(), m.status().value(), m.moderation().value(),
                m.rejectionReason() == null ? null : m.rejectionReason().value(),
                m.failureReason() == null ? null : m.failureReason().value(),
                m.contentType(), m.sizeBytes(), m.width(), m.height(), url, thumbUrl, m.createdAt(), m.readyAt(),
                upload == null ? null : new Upload(upload.url(), upload.method(), upload.fileField(), upload.fields(),
                        m.uploadExpiresAt()));
    }

    @Override
    public String toString() {
        return "MediaResponse[mediaId=" + mediaId + ", status=" + status + "]";
    }

    /** §2.4. */
    public record Deleted(UUID mediaId, boolean deleted) {
    }

}
