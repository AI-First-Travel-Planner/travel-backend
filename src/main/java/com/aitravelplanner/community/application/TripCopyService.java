package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.SharedTripMapper.SharedActivity;
import com.aitravelplanner.community.application.SharedTripMapper.SharedDay;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.community.persistence.TripCopyRepository;
import com.aitravelplanner.itinerary.application.ItineraryCopier;
import com.aitravelplanner.itinerary.application.ItineraryCopier.CopyActivity;
import com.aitravelplanner.itinerary.application.ItineraryCopier.CopyDay;
import com.aitravelplanner.itinerary.application.ItineraryLegRecalculator;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.application.TripValidator;
import com.aitravelplanner.trip.domain.Trip;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Chép chuyến được chia sẻ thành chuyến riêng của người gọi ({@code community-api.md} v0.1.2 §2.9, TASK-060). */
@Service
public class TripCopyService {

    private static final Logger log = LoggerFactory.getLogger(TripCopyService.class);
    private static final String END_DATE = "endDate";

    private final SharedTripQueryService sharedTrips;
    private final TripCopyRepository copies;
    private final TripService trips;
    private final ItineraryCopier copier;
    private final ItineraryLegRecalculator legs;
    private final SharedTripRepository shares;
    private final PlaceService places;
    private final TransactionTemplate tx;

    public TripCopyService(SharedTripQueryService sharedTrips, TripCopyRepository copies, TripService trips,
                           ItineraryCopier copier, ItineraryLegRecalculator legs, SharedTripRepository shares,
                           PlaceService places, TransactionTemplate tx) {
        this.sharedTrips = sharedTrips;
        this.copies = copies;
        this.trips = trips;
        this.copier = copier;
        this.legs = legs;
        this.shares = shares;
        this.places = places;
        this.tx = tx;
    }

    /**
     * Một giao dịch (tham gia giao dịch idempotency): xem được (FR-T060-1, không ⇒ {@code 404}) → không phải chuyến
     * của mình ({@code 422 COMMUNITY_COPY_OWN_TRIP}) → khoá theo cặp người chép, chuyến chia sẻ → đã chép ⇒ trả chuyến
     * cũ, bỏ qua body → nguồn còn lịch ({@code 409}) → tạo chuyến (lỗi như tạo chuyến) → chép lịch → ghi nhận. Chặng
     * tính sau khi giao dịch xong: {@link #routeLegs}.
     */
    public Result copy(AccountRef viewer, String rawSharedTripId, String startDate, Long budgetVnd,
                       Integer travelerCount) {
        return tx.execute(s -> {
            SharedTrip shared = sharedTrips.view(viewer, rawSharedTripId);
            if (shared.isMine()) {
                throw new ApiException(ErrorCode.COMMUNITY_COPY_OWN_TRIP);
            }
            copies.lock(viewer.id(), shared.id());
            Optional<UUID> existing = copies.find(viewer.id(), shared.id());
            if (existing.isPresent()) {
                return new Result(existing.get(), false, Set.of());
            }
            if (shared.itinerary() == null || shared.itinerary().days().isEmpty()) {
                throw new ApiException(ErrorCode.COMMUNITY_COPY_NO_ITINERARY);
            }
            List<SharedDay> days = shared.itinerary().days();
            UUID sourceTripId = shares.findVisible(shared.id(), viewer.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND)).tripId();
            // Bài chia sẻ đọc cả nơi đã ngừng dùng; lịch của người chép chỉ giữ nơi đang dùng (sửa tay sẽ từ chối nơi
            // ngừng dùng bằng PLACE_NOT_ALLOWED).
            Set<UUID> active = places.activePlaces(days.stream().flatMap(d -> d.activities().stream())
                    .map(a -> a.place().id()).distinct().toList()).keySet();
            Trip trip = create(viewer, shared, days.size(), startDate, budgetVnd, travelerCount);
            Set<UUID> dayIds = copier.copy(trip.id(), sourceTripId, shared.id(), shared.itinerary().timezone(),
                    trip.startDate(), days.stream().map(d -> copyDay(d, active)).toList());
            copies.insert(viewer.id(), shared.id(), trip.id(), Instant.now().truncatedTo(ChronoUnit.MILLIS));
            log.info("shared trip copied sharedTripId={} tripId={}", shared.id(), trip.id());
            return new Result(trip.id(), true, dayIds);
        });
    }

    /**
     * Tạo chuyến qua {@code TripService.create} (FR-T060-2): điểm đến theo thứ tự gốc, {@code endDate} theo số ngày.
     * {@code endDate} không phải trường của request ⇒ bỏ lỗi của nó (sai {@code startDate} đã có lỗi riêng).
     */
    private Trip create(AccountRef viewer, SharedTrip shared, int dayCount, String startDate, Long budgetVnd,
                        Integer travelerCount) {
        String endDate = null;
        try {
            if (startDate != null) {
                endDate = LocalDate.parse(startDate).plusDays(dayCount - 1L).toString();
            }
        } catch (DateTimeParseException malformed) {
            endDate = null;
        }
        TripValidator.Input input = new TripValidator.Input(
                shared.destinations().stream().map(d -> d.id().toString()).toList(), startDate, endDate, budgetVnd,
                null, null, travelerCount != null ? travelerCount : shared.travelerCount(), null, null, null);
        try {
            return trips.create(viewer, input);
        } catch (ApiException e) {
            if (e.code() != ErrorCode.TRIP_VALIDATION_FAILED
                    || !(e.details().get(ApiError.DETAIL_FIELD_ERRORS) instanceof Collection<?> errors)) {
                throw e;
            }
            List<?> kept = errors.stream()
                    .filter(f -> !(f instanceof FieldErrorItem item && END_DATE.equals(item.field())))
                    .toList();
            if (kept.isEmpty() || kept.size() == errors.size()) {
                throw e;
            }
            throw new ApiException(ErrorCode.TRIP_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, kept));
        }
    }

    /**
     * Tính chặng nội thành cho chuyến vừa chép (FR-T060-3). Gọi <b>sau</b> khi giao dịch chép đã commit, ngoài mọi giao
     * dịch: không giữ khoá trong lúc gọi dịch vụ tuyến, lỗi ở đây không rollback chuyến đã chép — chặng thiếu như khi
     * sửa tay (TASK-033). Lần chép trả chuyến cũ ⇒ không làm gì.
     */
    public void routeLegs(AccountRef viewer, Result copied) {
        if (!copied.isNew()) {
            return;
        }
        try {
            legs.recalculate(viewer, copied.tripId().toString(), 1, copied.dayIds());
        } catch (RuntimeException e) {
            log.warn("copied itinerary legs not recalculated tripId={}: {}", copied.tripId(), e.toString());
        }
    }

    private static CopyDay copyDay(SharedDay d, Set<UUID> activePlaces) {
        return new CopyDay(d.destinationId(), d.isIntercityTravelDay(), d.activities().stream()
                .filter(a -> activePlaces.contains(a.place().id())).map(TripCopyService::copyActivity).toList());
    }

    private static CopyActivity copyActivity(SharedActivity a) {
        return new CopyActivity(a.place().id(), a.startTime(), a.endTime());
    }

    public record Result(UUID tripId, boolean isNew, Set<UUID> dayIds) {
    }
}
