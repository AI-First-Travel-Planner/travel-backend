package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.persistence.SavedCheckInRepository;
import com.aitravelplanner.community.persistence.SavedPlaceRepository;
import com.aitravelplanner.community.persistence.SavedTripRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** {@code GET /community/me/saved} ({@code community-api.md} v0.1.2 §2.10, TASK-063). */
@Service
public class SavedListService {

    public static final String KIND_PLACE = "place";
    public static final String KIND_SHARED_TRIP = "shared_trip";
    public static final String KIND_CHECK_IN = "check_in";

    private final SavedPlaceRepository savedPlaces;
    private final SavedTripRepository savedTrips;
    private final PlaceService places;
    private final SharedTripQueryService sharedTrips;
    private final SavedCheckInRepository savedCheckIns;
    private final CheckInQueryService checkIns;
    private final TransactionTemplate tx;

    public SavedListService(SavedPlaceRepository savedPlaces, SavedTripRepository savedTrips, PlaceService places,
                            SharedTripQueryService sharedTrips, SavedCheckInRepository savedCheckIns,
                            CheckInQueryService checkIns, TransactionTemplate tx) {
        this.savedPlaces = savedPlaces;
        this.savedTrips = savedTrips;
        this.places = places;
        this.sharedTrips = sharedTrips;
        this.savedCheckIns = savedCheckIns;
        this.checkIns = checkIns;
        this.tx = tx;
    }

    /**
     * FR-T063-1, 2: {@code kind} bắt buộc; lưu gần nhất trước. {@code place} bỏ nơi ngừng dùng; {@code shared_trip},
     * {@code check_in} chỉ bài còn xem được. {@code total} đếm sau khi lọc.
     */
    public Result list(AccountRef viewer, String kind, int limit, int offset) {
        if (KIND_PLACE.equals(kind)) {
            return places(viewer, limit, offset);
        }
        if (KIND_SHARED_TRIP.equals(kind)) {
            return trips(viewer, limit, offset);
        }
        if (KIND_CHECK_IN.equals(kind)) {
            return checkIns(viewer, limit, offset);
        }
        throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS,
                List.of(new FieldErrorItem("kind", ErrorCode.COMMON_VALIDATION_FAILED.name(),
                        ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
    }

    private Result places(AccountRef viewer, int limit, int offset) {
        List<SavedPlaceRepository.Saved> all = tx.execute(s -> savedPlaces.allOf(viewer.id()));
        Map<UUID, Place> active = places.activePlaces(all.stream().map(SavedPlaceRepository.Saved::placeId).toList());
        List<Item> kept = all.stream().filter(sp -> active.containsKey(sp.placeId()))
                .map(sp -> new Item(KIND_PLACE, sp.savedAt(), sp.note(), active.get(sp.placeId()), null, null))
                .toList();
        int from = Math.min(offset, kept.size());
        int to = Math.min(from + limit, kept.size());
        return new Result(kept.subList(from, to), limit, offset, kept.size());
    }

    private Result trips(AccountRef viewer, int limit, int offset) {
        return tx.execute(s -> {
            SharedTripRepository.Page<SavedTripRepository.Saved> page =
                    savedTrips.pageVisible(viewer.id(), limit, offset);
            Map<UUID, SharedTrip> byId = new HashMap<>();
            sharedTrips.assembleList(page.items().stream().map(SavedTripRepository.Saved::row).toList(), viewer.id())
                    .forEach(t -> byId.put(t.id(), t));
            List<Item> items = new ArrayList<>();
            for (SavedTripRepository.Saved sv : page.items()) {
                SharedTrip t = byId.get(sv.row().id());
                if (t != null) {
                    items.add(new Item(KIND_SHARED_TRIP, sv.savedAt(), null, null, t, null));
                }
            }
            return new Result(items, limit, offset, page.total());
        });
    }

    private Result checkIns(AccountRef viewer, int limit, int offset) {
        return tx.execute(s -> {
            SharedTripRepository.Page<SavedCheckInRepository.Saved> page =
                    savedCheckIns.pageVisible(viewer.id(), limit, offset);
            Map<UUID, Instant> savedAt = new HashMap<>();
            page.items().forEach(sv -> savedAt.put(sv.row().id(), sv.savedAt()));
            List<Item> items = checkIns.assemble(page.items().stream().map(SavedCheckInRepository.Saved::row).toList(),
                            viewer.id()).stream()
                    .map(c -> new Item(KIND_CHECK_IN, savedAt.get(c.id()), null, null, null, c)).toList();
            return new Result(items, limit, offset, page.total());
        });
    }

    /** {@code SavedItem} (§3.9): đúng một trong ba trường cuối khác {@code null}. */
    public record Item(String kind, Instant savedAt, String note, Place place, SharedTrip sharedTrip,
                       CheckIn checkIn) {
    }

    public record Result(List<Item> items, int limit, int offset, long total) {
    }
}
