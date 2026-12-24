package com.aitravelplanner.itinerary.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.UUID;

/**
 * Bảng {@code itinerary} (V8, TASK-016). {@code version} tăng tay mỗi lần lưu — mọi lần ghi giữ khoá dòng chuyến đi
 * nên không dùng {@code @Version} của JPA.
 */
@Entity
@Table(name = "itinerary")
public class ItineraryEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "trip_id", nullable = false)
    private UUID tripId;

    @Column(nullable = false)
    private int version;

    @Column(name = "source_option_kind", nullable = false)
    private String sourceOptionKind;

    @Column(name = "source_option_id", nullable = false)
    private UUID sourceOptionId;

    @Column(nullable = false)
    private String timezone;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unscheduled_suggestions", nullable = false, columnDefinition = "jsonb")
    private String unscheduledSuggestions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "lodging_options", nullable = false, columnDefinition = "jsonb")
    private String lodgingOptions;

    @Column(name = "selected_at", nullable = false)
    private Instant selectedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew;

    protected ItineraryEntity() {
    }

    public static ItineraryEntity create(UUID id, UUID tripId) {
        ItineraryEntity e = new ItineraryEntity();
        e.id = id;
        e.tripId = tripId;
        e.version = 0;
        e.isNew = true;
        return e;
    }

    /** Thay nội dung bằng phương án vừa chọn; {@code version} + 1 (lịch trình mới ⇒ 1). */
    public void select(String kind, UUID optionId, String timezone, String unscheduledSuggestions,
                       String lodgingOptions, Instant now) {
        this.version = this.version + 1;
        this.sourceOptionKind = kind;
        this.sourceOptionId = optionId;
        this.timezone = timezone;
        this.unscheduledSuggestions = unscheduledSuggestions;
        this.lodgingOptions = lodgingOptions;
        this.selectedAt = now;
        this.updatedAt = now;
    }

    /** Lưu sửa tay hoặc đổi cờ cố định (TASK-025, TASK-027): {@code version} + 1. Gọi khi đang giữ khoá chuyến đi. */
    public void markEdited(Instant now) {
        this.version = this.version + 1;
        this.updatedAt = now;
    }

    /** Thay "gợi ý chưa xếp giờ" (chuỗi JSON) sau khi đưa địa điểm vào lịch (TASK-026). */
    public void replaceUnscheduledSuggestions(String unscheduledSuggestions) {
        this.unscheduledSuggestions = unscheduledSuggestions;
    }

    /** Đổi nơi ở (chuỗi JSON, TASK-078). */
    public void replaceLodgingOptions(String lodgingOptions) {
        this.lodgingOptions = lodgingOptions;
    }

    public UUID getTripId() {
        return tripId;
    }

    public int getVersion() {
        return version;
    }

    public String getSourceOptionKind() {
        return sourceOptionKind;
    }

    public UUID getSourceOptionId() {
        return sourceOptionId;
    }

    public String getTimezone() {
        return timezone;
    }

    public String getUnscheduledSuggestions() {
        return unscheduledSuggestions;
    }

    public String getLodgingOptions() {
        return lodgingOptions;
    }

    public Instant getSelectedAt() {
        return selectedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }
}
