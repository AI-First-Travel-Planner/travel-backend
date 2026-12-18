package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.application.SharedTripMapper.SharedTrip;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.community.persistence.PostCommentRepository;
import com.aitravelplanner.community.persistence.PostLikeRepository;
import com.aitravelplanner.community.persistence.PostLikeRepository.Likes;
import com.aitravelplanner.community.persistence.SavedTripRepository;
import com.aitravelplanner.community.persistence.SavedTripRepository.Saves;
import com.aitravelplanner.community.persistence.TripCopyRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import com.aitravelplanner.itinerary.application.SharedItineraryReader;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.domain.Trip;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Xem chuyến được chia sẻ (FR-CD-48, TASK-054): theo id, theo link, trang người đăng. Lịch, ngày, chi phí đọc lúc gọi
 * (R-08.2); không có quyền ⇒ {@code 404} như không tồn tại. Dựng theo lô (không N+1). Log chỉ id.
 */
@Service
public class SharedTripQueryService {

    private final SharedTripRepository shares;
    private final TripDirectory trips;
    private final SharedItineraryReader itineraries;
    private final CommunityAccess access;
    private final CommunityProfileRepository profiles;
    private final AccountService accounts;
    private final PostCommentRepository comments;
    private final PostLikeRepository postLikes;
    private final TripCopyRepository copies;
    private final SavedTripRepository saves;
    private final TransactionTemplate tx;

    public SharedTripQueryService(SharedTripRepository shares, TripDirectory trips,
                                  SharedItineraryReader itineraries, CommunityAccess access,
                                  CommunityProfileRepository profiles, AccountService accounts,
                                  PostCommentRepository comments, PostLikeRepository postLikes,
                                  TripCopyRepository copies, SavedTripRepository saves,
                                  TransactionTemplate tx) {
        this.shares = shares;
        this.trips = trips;
        this.itineraries = itineraries;
        this.access = access;
        this.profiles = profiles;
        this.accounts = accounts;
        this.comments = comments;
        this.postLikes = postLikes;
        this.copies = copies;
        this.saves = saves;
        this.tx = tx;
    }

    public SharedTrip view(AccountRef viewer, String sharedTripId) {
        UUID id = parseOrNotFound(sharedTripId);
        return tx.execute(s -> shares.findVisible(id, viewer.id())
                .flatMap(row -> assemble(List.of(row), viewer.id(), false).stream().findFirst())
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND)));
    }

    /** Mở bằng link hiện tại: ghi quyền cho người xem rồi trả chuyến (FR-T054-2). */
    public SharedTrip viewByLink(AccountRef viewer, String linkToken) {
        return tx.execute(s -> {
            Row row = shares.findByLink(linkToken, viewer.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND));
            if (!row.ownerId().equals(viewer.id())) {
                shares.grantLinkAccess(row.id(), viewer.id(), linkToken, Instant.now().truncatedTo(ChronoUnit.MILLIS));
            }
            return assemble(List.of(row), viewer.id(), false).stream().findFirst()
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND));
        });
    }

    /** Trang người đăng (FR-T054-4): {@code public}; chính mình ⇒ thêm {@code link}. */
    public Page listOfAuthor(AccountRef viewer, UUID owner, int limit, int offset) {
        return tx.execute(s -> {
            boolean self = viewer.id().equals(owner);
            if (!self) {
                // Chặn hai chiều ⇒ như không có (community-api §2, R-12.1); hồ sơ riêng tư ⇒ 403 (R-12.4).
                if (!accounts.exists(owner) || access.isBlockedEitherWay(owner, viewer.id())) {
                    throw new ApiException(ErrorCode.COMMUNITY_PROFILE_NOT_FOUND);
                }
                boolean isPublic = profiles.find(owner).map(CommunityProfile::visibility)
                        .orElse(ProfileVisibility.PRIVATE) == ProfileVisibility.PUBLIC;
                if (!isPublic) {
                    throw new ApiException(ErrorCode.COMMUNITY_PROFILE_PRIVATE);
                }
            }
            SharedTripRepository.Page<Row> rows = shares.pageByOwner(owner, self, limit, offset);
            return new Page(assemble(rows.items(), viewer.id(), true), limit, offset, rows.total());
        });
    }

    /** Dựng danh sách theo lô cho module {@code community} (bảng tin TASK-056): bỏ dòng không dựng được. */
    List<SharedTrip> assembleList(List<Row> rows, UUID viewer) {
        return assemble(rows, viewer, true);
    }

    /**
     * Dựng theo lô, giữ thứ tự {@code rows}; chuyến vừa bị xoá ⇒ bỏ dòng. Lịch trình không dựng được (OQ-BE-12):
     * danh sách ({@code skipUnreadable}) bỏ dòng đó; xem một chuyến ⇒ lỗi như {@code GET …/itinerary} của chủ.
     */
    private List<SharedTrip> assemble(List<Row> rows, UUID viewer, boolean skipUnreadable) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Trip> tripById = trips.findAll(rows.stream().map(Row::tripId).toList());
        SharedItineraryReader.Result read = itineraries.readAll(List.copyOf(tripById.values()));
        Map<UUID, ProfileSummary> authors = access.summaries(rows.stream().map(Row::ownerId).distinct().toList(),
                viewer);
        Map<UUID, Integer> commentCounts = comments.countByPosts(rows.stream().map(Row::id).toList());
        Map<UUID, Likes> likeCounts = postLikes.likesOf(rows.stream().map(Row::id).toList(), viewer);
        Map<UUID, UUID> copied = copies.copiedTrips(viewer, rows.stream().map(Row::id).toList());
        Map<UUID, Saves> saveCounts = saves.savesOf(rows.stream().map(Row::id).toList(), viewer);
        List<SharedTrip> out = new ArrayList<>();
        for (Row row : rows) {
            Trip trip = tripById.get(row.tripId());
            if (trip == null) {
                continue;
            }
            if (read.unreadable().contains(trip.id())) {
                if (skipUnreadable) {
                    continue;
                }
                throw new IllegalStateException("shared trip itinerary unreadable sharedTripId=" + row.id());
            }
            Likes liked = likeCounts.getOrDefault(row.id(), Likes.NONE);
            Saves saved = saveCounts.getOrDefault(row.id(), Saves.NONE);
            out.add(SharedTripMapper.map(row, trip, read.views().get(trip.id()), authors.get(row.ownerId()),
                    viewer, commentCounts.getOrDefault(row.id(), 0), liked.count(), liked.likedByViewer(),
                    copied.get(row.id()), saved.count(), saved.savedByViewer()));
        }
        return out;
    }

    private static UUID parseOrNotFound(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.COMMUNITY_SHARED_TRIP_NOT_FOUND);
        }
    }

    public record Page(List<SharedTrip> items, int limit, int offset, long total) {
    }
}
