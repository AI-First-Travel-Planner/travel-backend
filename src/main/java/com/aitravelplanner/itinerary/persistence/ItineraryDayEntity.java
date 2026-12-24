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

import java.time.LocalDate;
import java.util.UUID;

/** Bảng {@code itinerary_day} (V8, TASK-016). */
@Entity
@Table(name = "itinerary_day")
public class ItineraryDayEntity implements Persistable<UUID> {

    @Id
    private UUID id;

    @Column(name = "itinerary_id", nullable = false)
    private UUID itineraryId;

    @Column(name = "day_date", nullable = false)
    private LocalDate dayDate;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "day_index", nullable = false)
    private int dayIndex;

    @Column(name = "destination_id", nullable = false)
    private UUID destinationId;

    @Column(name = "is_intercity_travel_day", nullable = false)
    private boolean intercityTravelDay;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "dining_options", nullable = false, columnDefinition = "jsonb")
    private String diningOptions;

    @Transient
    private boolean isNew;

    protected ItineraryDayEntity() {
    }

    public static ItineraryDayEntity of(UUID id, UUID itineraryId, LocalDate date, int dayIndex, UUID destinationId,
                                        boolean intercityTravelDay, String diningOptions) {
        ItineraryDayEntity e = new ItineraryDayEntity();
        e.id = id;
        e.itineraryId = itineraryId;
        e.dayDate = date;
        e.dayIndex = dayIndex;
        e.destinationId = destinationId;
        e.intercityTravelDay = intercityTravelDay;
        e.diningOptions = diningOptions;
        e.isNew = true;
        return e;
    }

    public LocalDate getDayDate() {
        return dayDate;
    }

    public int getDayIndex() {
        return dayIndex;
    }

    public UUID getItineraryId() {
        return itineraryId;
    }

    public UUID getDestinationId() {
        return destinationId;
    }

    public boolean isIntercityTravelDay() {
        return intercityTravelDay;
    }

    /** Đổi quán của ngày (chuỗi JSON, TASK-078). */
    public void replaceDiningOptions(String diningOptions) {
        this.diningOptions = diningOptions;
    }

    public String getDiningOptions() {
        return diningOptions;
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
