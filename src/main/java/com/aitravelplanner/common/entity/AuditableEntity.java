package com.aitravelplanner.common.entity;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Entity có audit tracking: ghi lại thời gian tạo và cập nhật.
 * Kế thừa từ {@link BaseEntity} để có ID khóa chính.
 * Sử dụng {@link AuditingEntityListener} để tự động cập nhật timestamp.
 * 
 * Timestamps luôn dùng UTC ({@link Instant}), được convert sang {@link LocalDateTime}
 * với timezone riêng khi cần hiển thị cho người dùng.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public abstract class AuditableEntity extends BaseEntity {

    /**
     * Thời gian tạo entity (UTC).
     * Tự động được Spring Data JPA gán giá trị khi entity lần đầu được lưu.
     */
    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    @Schema(description = "Thời gian tạo (UTC)", example = "2026-11-03T12:03:06Z")
    private Instant createdAt;

    /**
     * Thời gian cập nhật gần nhất (UTC).
     * Tự động được Spring Data JPA cập nhật mỗi khi entity thay đổi.
     */
    @LastModifiedDate
    @Column(name = "updated_at", nullable = false)
    @Schema(description = "Thời gian cập nhật lần cuối (UTC)", example = "2026-11-03T12:03:06Z")
    private Instant updatedAt;

    /**
     * Constructor dùng để set ID (kế thừa từ BaseEntity).
     *
     * @param id ID của entity
     */
    protected AuditableEntity(Long id) {
        super(id);
    }

    /**
     * Convert {@code createdAt} (UTC Instant) sang LocalDateTime với timezone chỉ định.
     * Dùng khi cần hiển thị thời gian cho người dùng theo múi giờ địa phương.
     *
     * @param zoneId timezone (ví dụ: ZoneId.of("Asia/Ho_Chi_Minh"))
     * @return LocalDateTime với timezone đã chỉ định, hoặc null nếu createdAt chưa được set
     */
    public LocalDateTime getCreatedAtInZone(ZoneId zoneId) {
        return createdAt == null ? null : LocalDateTime.ofInstant(createdAt, zoneId);
    }

    /**
     * Convert {@code updatedAt} (UTC Instant) sang LocalDateTime với timezone chỉ định.
     * Dùng khi cần hiển thị thời gian cho người dùng theo múi giờ địa phương.
     *
     * @param zoneId timezone (ví dụ: ZoneId.of("Asia/Ho_Chi_Minh"))
     * @return LocalDateTime với timezone đã chỉ định, hoặc null nếu updatedAt chưa được set
     */
    public LocalDateTime getUpdatedAtInZone(ZoneId zoneId) {
        return updatedAt == null ? null : LocalDateTime.ofInstant(updatedAt, zoneId);
    }

    /**
     * Kiểm tra xem entity đã bị cập nhật sau khi được tạo.
     * Nếu createdAt == updatedAt thì entity chưa bị chỉnh sửa.
     *
     * @return true nếu entity đã bị cập nhật, false nếu chỉ vừa được tạo
     */
    public boolean isModified() {
        return createdAt != null && updatedAt != null && !createdAt.equals(updatedAt);
    }
}
