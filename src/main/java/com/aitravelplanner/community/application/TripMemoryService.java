package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.domain.TripMemory;
import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.community.persistence.CheckInRepository.TripPhoto;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.TripService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Kỷ niệm của chuyến ({@code community-api.md} v0.6 §2.13, TASK-220): ảnh của các bài check-in đang gắn chuyến, tính lúc
 * đọc nên gỡ chuyến, đổi ảnh, xoá bài là Kỷ niệm đổi theo ngay. Mọi thành viên có tài khoản xem được.
 */
@Service
public class TripMemoryService {

    private final TripService trips;
    private final CheckInRepository checkIns;
    private final CheckInQueryService queries;
    private final CommunityAccess access;
    private final MediaService media;
    private final TransactionTemplate tx;

    public TripMemoryService(TripService trips, CheckInRepository checkIns, CheckInQueryService queries,
                             CommunityAccess access, MediaService media, TransactionTemplate tx) {
        this.trips = trips;
        this.checkIns = checkIns;
        this.queries = queries;
        this.access = access;
        this.media = media;
        this.tx = tx;
    }

    /** @throws com.aitravelplanner.common.api.ApiException {@code TRIP_NOT_FOUND} khi không phải thành viên */
    public Page list(AccountRef viewer, String tripId, int limit, int offset) {
        return tx.execute(s -> {
            UUID trip = trips.get(viewer, tripId).id();
            SharedTripRepository.Page<TripPhoto> rows = checkIns.pageOfTrip(trip, viewer.id(), limit, offset);
            if (rows.items().isEmpty()) {
                return new Page(List.of(), limit, offset, rows.total());
            }
            Map<UUID, MediaRef> photos = media.refs(rows.items().stream().map(TripPhoto::mediaId).toList());
            Map<UUID, ProfileSummary> authors = access.summaries(
                    rows.items().stream().map(p -> p.post().ownerId()).distinct().toList(), viewer.id());
            Map<UUID, Place> places = queries.placesOf(rows.items().stream().map(TripPhoto::post).toList());
            return new Page(rows.items().stream().filter(p -> photos.containsKey(p.mediaId())).map(p -> {
                Place place = places.get(p.post().placeId());
                return new TripMemory(p.mediaId(), photos.get(p.mediaId()), TripMemory.SOURCE_CHECK_IN,
                        p.canOpen() ? p.post().id() : null, place == null ? null : place.name(),
                        p.post().visitedOn(), authors.get(p.post().ownerId()), p.post().createdAt());
            }).toList(), limit, offset, rows.total());
        });
    }

    public record Page(List<TripMemory> items, int limit, int offset, long total) {
    }
}
