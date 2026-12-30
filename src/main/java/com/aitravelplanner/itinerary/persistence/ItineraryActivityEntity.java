package com.aitravelplanner.itinerary.persistence;

import com.aitravelplanner.itinerary.domain.ActivityExtras;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

/** Bảng {@code itinerary_activity} (V8, TASK-016). {@code place_id} trỏ dữ liệu địa điểm đọc qua {@code PlaceService}. */
@Entity
@Table(name = "itinerary_activity")
public class ItineraryActivityEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "day_id", nullable = false)
    private UUID dayId;

    @Column(name = "place_id", nullable = false)
    private UUID placeId;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "is_pinned", nullable = false)
    private boolean pinned;

    @Column(name = "is_manually_edited", nullable = false)
    private boolean manuallyEdited;

    @Column(name = "note")
    private String note;

    @Column(name = "budget_vnd")
    private Long budgetVnd;

    @Column(name = "backup_place_id")
    private UUID backupPlaceId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Transient
    private boolean isNew;

    protected ItineraryActivityEntity() {
    }

    public static ItineraryActivityEntity of(UUID id, UUID dayId, UUID placeId, LocalTime start, LocalTime end,
                                             boolean pinned, boolean manuallyEdited, Instant now) {
        ItineraryActivityEntity e = new ItineraryActivityEntity();
        e.id = id;
        e.dayId = dayId;
        e.placeId = placeId;
        e.startTime = start;
        e.endTime = end;
        e.pinned = pinned;
        e.manuallyEdited = manuallyEdited;
        e.createdAt = now;
        e.updatedAt = now;
        e.isNew = true;
        return e;
    }

    /** Sửa tay (TASK-025): đặt ngày, địa điểm, giờ; {@code manuallyEdited} do bộ kiểm tính. */
    public void edit(UUID dayId, UUID placeId, LocalTime start, LocalTime end, boolean manuallyEdited, Instant now) {
        this.dayId = dayId;
        this.placeId = placeId;
        this.startTime = start;
        this.endTime = end;
        this.manuallyEdited = manuallyEdited;
        this.updatedAt = now;
    }

    /** Đặt cờ cố định; không tính là sửa tay ({@code itinerary-api.md} §2.9). */
    public void pin(boolean pinned, Instant now) {
        this.pinned = pinned;
        this.updatedAt = now;
    }

    /** Đặt cả ghi chú, ngân sách riêng, nơi dự phòng; không tính là sửa tay (TASK-189). Giá trị phải đã qua bộ kiểm. */
    public void attach(ActivityExtras extras, Instant now) {
        this.note = extras.note();
        this.budgetVnd = extras.budgetVnd();
        this.backupPlaceId = extras.backupPlaceId();
        this.updatedAt = now;
    }

    public ActivityExtras extras() {
        return new ActivityExtras(note, budgetVnd, backupPlaceId);
    }

    /** Hai nơi đổi chỗ, tính là sửa tay (TASK-191). Phải đang có nơi dự phòng. */
    public void swapWithBackup(Instant now) {
        UUID old = placeId;
        this.placeId = backupPlaceId;
        this.backupPlaceId = old;
        this.manuallyEdited = true;
        this.updatedAt = now;
    }

    public UUID getDayId() {
        return dayId;
    }

    public UUID getPlaceId() {
        return placeId;
    }

    public LocalTime getStartTime() {
        return startTime;
    }

    public LocalTime getEndTime() {
        return endTime;
    }

    public boolean isPinned() {
        return pinned;
    }

    public boolean isManuallyEdited() {
        return manuallyEdited;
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
