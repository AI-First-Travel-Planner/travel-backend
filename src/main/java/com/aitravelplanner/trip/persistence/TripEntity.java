package com.aitravelplanner.trip.persistence;

import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.trip.domain.Trip;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/** Bảng {@code trip} + {@code trip_destination} (V5). Ghi cả hai bảng trong cùng giao dịch của service. */
@Entity
@Table(name = "trip")
public class TripEntity implements Persistable<UUID> {

    @Id
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(name = "account_id", nullable = false, columnDefinition = "uuid")
    private UUID accountId;

    @Column(nullable = false)
    private Integer version;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "budget_vnd", nullable = false)
    private Long budgetVnd;

    @Column(name = "departure_time")
    private LocalTime departureTime;

    @Column(name = "return_time")
    private LocalTime returnTime;

    @JdbcTypeCode(SqlTypes.SMALLINT)
    @Column(name = "traveler_count")
    private Integer travelerCount;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(columnDefinition = "varchar(32)[]")
    private String[] interests;

    @Column(name = "preferred_transport", length = 32)
    private String preferredTransport;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(name = "itinerary_mismatch", nullable = false)
    private Boolean itineraryMismatch;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "itinerary_mismatch_reasons", nullable = false, columnDefinition = "varchar(32)[]")
    private String[] itineraryMismatchReasons;

    @Column(name = "created_at", nullable = false, columnDefinition = "timestamptz")
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "timestamptz")
    private Instant updatedAt;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "trip_destination", joinColumns = @JoinColumn(name = "trip_id"))
    @OrderBy("position ASC")
    @BatchSize(size = 50) // danh sách tối đa 50 chuyến/trang ⇒ nạp điểm đến theo lô, không N+1 (TASK-006)
    private List<TripDestinationEntity> destinations = new ArrayList<>();

    @Transient
    private boolean isNew;

    protected TripEntity() {
    }

    public static TripEntity create(UUID id, UUID accountId, Trip.Draft draft, String timezone, Instant now) {
        TripEntity e = new TripEntity();
        e.id = id;
        e.accountId = accountId;
        e.version = 1;
        e.startDate = draft.startDate();
        e.endDate = draft.endDate();
        e.budgetVnd = draft.budgetVnd();
        e.departureTime = draft.departureTime();
        e.returnTime = draft.returnTime();
        e.travelerCount = draft.travelerCount();
        e.interests = draft.interests() == null ? null
                : draft.interests().stream().map(Interest::value).toArray(String[]::new);
        e.preferredTransport = draft.preferredTransport() == null ? null : draft.preferredTransport().value();
        e.timezone = timezone;
        e.itineraryMismatch = false;
        e.itineraryMismatchReasons = new String[0];
        e.createdAt = now;
        e.updatedAt = now;
        List<UUID> ids = draft.destinationIds();
        for (int i = 0; i < ids.size(); i++) {
            e.destinations.add(new TripDestinationEntity(i + 1, ids.get(i)));
        }
        e.isNew = true;
        return e;
    }

    /** @param destinationNames tên hiển thị theo id, lấy từ danh mục của module trip */
    public Trip toDomain(Map<UUID, String> destinationNames) {
        List<Trip.Stop> stops = new ArrayList<>(destinations.size());
        for (TripDestinationEntity d : destinations) {
            stops.add(new Trip.Stop(d.destinationId(), destinationNames.get(d.destinationId()), d.position()));
        }
        return new Trip(id, accountId, version, List.copyOf(stops), startDate, endDate, timezone, budgetVnd,
                departureTime, returnTime, travelerCount,
                interests == null ? null : parseAll(interests, v -> Interest.parse(v).orElseThrow()),
                preferredTransport == null ? null : TransportMode.parse(preferredTransport).orElseThrow(),
                itineraryMismatch, List.of(itineraryMismatchReasons), createdAt, updatedAt);
    }

    private static <T> List<T> parseAll(String[] values, Function<String, T> parse) {
        return Arrays.stream(values).map(parse).toList();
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

    @Override
    public String toString() {
        return "TripEntity[id=" + id + "]";
    }
}
