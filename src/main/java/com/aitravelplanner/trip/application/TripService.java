package com.aitravelplanner.trip.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.Trip;
import com.aitravelplanner.trip.persistence.TripEntity;
import com.aitravelplanner.trip.persistence.TripRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Tạo, đọc, liệt kê, xoá chuyến đi (FR-BE-15, 16, 17, 19). Chỉ đọc/ghi chuyến đi của tài khoản trong token (R-03).
 * Không đọc hồ sơ du lịch ở đây — giá trị hiệu lực (FR-BE-20) thuộc nhóm Luồng AI.
 */
@Service
public class TripService {

    private static final Logger log = LoggerFactory.getLogger(TripService.class);

    private final TripRepository trips;
    private final DestinationService destinations;
    private final TransactionTemplate tx;
    private final Clock clock;

    public TripService(TripRepository trips, DestinationService destinations, TransactionTemplate tx, Clock clock) {
        this.trips = trips;
        this.destinations = destinations;
        this.tx = tx;
        this.clock = clock;
    }

    /** @throws ApiException {@code TRIP_VALIDATION_FAILED} kèm mọi lỗi trường; không ghi gì khi lỗi */
    public Trip create(AccountRef account, TripValidator.Input input) {
        List<Destination> catalog = destinations.all();
        Set<UUID> supported = catalog.stream().map(Destination::id).collect(Collectors.toSet());
        TripValidator.Result result = TripValidator.validate(input, supported, clock);
        if (result instanceof TripValidator.Invalid invalid) {
            throw new ApiException(ErrorCode.TRIP_VALIDATION_FAILED,
                    Map.of(ApiError.DETAIL_FIELD_ERRORS, invalid.fieldErrors()));
        }
        Trip.Draft draft = ((TripValidator.Valid) result).draft();
        Instant now = Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
        TripEntity saved = tx.execute(s -> trips.saveAndFlush(
                TripEntity.create(UuidV7.next(), account.id(), draft, ClockConfig.BUSINESS_ZONE.getId(), now)));
        log.info("Trip created tripId={}", saved.getId());
        return saved.toDomain(names(catalog));
    }

    /** {@code tripId} không phải UUID, không có, hoặc của người khác ⇒ {@code TRIP_NOT_FOUND} (R-03). */
    public Trip get(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> trips.findByIdAndAccountId(id, account.id())
                .map(e -> e.toDomain(names))
                .orElseThrow(() -> new ApiException(ErrorCode.TRIP_NOT_FOUND)));
    }

    /** Một trang chuyến đi của tài khoản, sửa gần nhất trước (CQ-TR-02). */
    public Page list(AccountRef account, int limit, int offset) {
        Map<UUID, String> names = names(destinations.all());
        return tx.execute(s -> new Page(
                trips.findPageByAccountId(account.id(), limit, offset).stream().map(e -> e.toDomain(names)).toList(),
                limit, offset, trips.countByAccountId(account.id())));
    }

    /**
     * Xoá hẳn chuyến đi và điểm đến của nó (FK cascade). Không có, đã xoá, của người khác, hoặc id hỏng
     * ⇒ {@code TRIP_NOT_FOUND}, không xoá gì (R-03). Lịch trình/lượt tạo phương án nối khi có module đó (TASK-006 §11).
     *
     * @return thời điểm xoá (UTC, mili-giây)
     */
    public Instant delete(AccountRef account, String tripId) {
        UUID id = parseId(tripId);
        Integer deleted = tx.execute(s -> trips.deleteByIdAndAccountId(id, account.id()));
        if (deleted == null || deleted == 0) {
            throw new ApiException(ErrorCode.TRIP_NOT_FOUND);
        }
        log.info("Trip deleted tripId={}", id);
        return Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    }

    public record Page(List<Trip> items, int limit, int offset, long total) {
    }

    private static UUID parseId(String tripId) {
        try {
            if (tripId != null && tripId.length() == 36) {
                return UUID.fromString(tripId);
            }
        } catch (IllegalArgumentException ignored) {
            // rơi xuống TRIP_NOT_FOUND
        }
        throw new ApiException(ErrorCode.TRIP_NOT_FOUND);
    }

    private static Map<UUID, String> names(List<Destination> catalog) {
        return catalog.stream().collect(Collectors.toMap(Destination::id, Destination::name));
    }
}
