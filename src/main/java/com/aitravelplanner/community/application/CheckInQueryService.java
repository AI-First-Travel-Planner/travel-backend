package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.community.domain.CheckIn;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.community.persistence.CheckInRepository.Row;
import com.aitravelplanner.community.persistence.PostCommentRepository;
import com.aitravelplanner.community.persistence.PostLikeRepository;
import com.aitravelplanner.community.persistence.PostLikeRepository.Likes;
import com.aitravelplanner.community.persistence.SavedCheckInRepository;
import com.aitravelplanner.community.persistence.SavedTripRepository.Saves;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Đọc bài check-in ({@code community-api.md} v0.3 §2.12, §3.14; TASK-187, TASK-188): theo người đăng, theo id. Dựng theo
 * lô, không N+1; nơi đọc dữ liệu hiện tại, URL ảnh ký mỗi lần trả. Log chỉ id.
 */
@Service
public class CheckInQueryService {

    private final CheckInRepository checkIns;
    private final CommunityAccess access;
    private final PostLikeRepository likes;
    private final PostCommentRepository comments;
    private final SavedCheckInRepository saves;
    private final PlaceService places;
    private final DestinationService destinations;
    private final MediaService media;
    private final TransactionTemplate tx;

    public CheckInQueryService(CheckInRepository checkIns, CommunityAccess access, PostLikeRepository likes,
                               PostCommentRepository comments, SavedCheckInRepository saves, PlaceService places,
                               DestinationService destinations, MediaService media, TransactionTemplate tx) {
        this.checkIns = checkIns;
        this.access = access;
        this.likes = likes;
        this.comments = comments;
        this.saves = saves;
        this.places = places;
        this.destinations = destinations;
        this.media = media;
        this.tx = tx;
    }

    /** Bài {@code viewer} xem được; không ⇒ {@code 404 COMMUNITY_POST_NOT_FOUND}. */
    public CheckIn view(AccountRef viewer, UUID id) {
        return tx.execute(s -> checkIns.findVisible(id, viewer.id())
                .flatMap(row -> assemble(List.of(row), viewer.id()).stream().findFirst())
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND)));
    }

    /** Bài của {@code owner} mà người gọi xem được, mới đăng trước (FR-T187-9). */
    public Page listOfAuthor(AccountRef viewer, UUID owner, int limit, int offset) {
        return tx.execute(s -> {
            access.requireOpenProfile(owner, viewer.id());
            SharedTripRepository.Page<Row> rows = checkIns.pageByOwner(owner, viewer.id(), limit, offset);
            return new Page(assemble(rows.items(), viewer.id()), limit, offset, rows.total());
        });
    }

    /** Ảnh hiện tại của bài, cho kết quả {@code Idempotency-Key} phát lại; bài đã xoá ⇒ rỗng. */
    public List<MediaRef> photosOf(UUID checkInId) {
        return tx.execute(s -> {
            List<UUID> ids = checkIns.photosOf(List.of(checkInId)).getOrDefault(checkInId, List.of());
            return refs(ids, media.refs(ids));
        });
    }

    /** Dựng theo lô, giữ thứ tự {@code rows}. Gọi trong giao dịch đang mở. */
    List<CheckIn> assemble(List<Row> rows, UUID viewer) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = rows.stream().map(Row::id).toList();
        Map<UUID, ProfileSummary> authors = access.summaries(rows.stream().map(Row::ownerId).distinct().toList(),
                viewer);
        Map<UUID, String> destinationNames = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        Map<UUID, Place> placeById = placesOf(rows, destinationNames);
        Map<UUID, List<UUID>> photoIds = checkIns.photosOf(ids);
        Map<UUID, MediaRef> photos = media.refs(photoIds.values().stream().flatMap(List::stream).toList());
        Map<UUID, Likes> likeCounts = likes.likesOf(ids, viewer);
        Map<UUID, Integer> commentCounts = comments.countByPosts(ids);
        Map<UUID, Saves> saveCounts = saves.savesOf(ids, viewer);
        List<CheckIn> out = new ArrayList<>();
        for (Row r : rows) {
            Place p = placeById.get(r.placeId());
            if (p == null) {
                continue; // nguồn địa điểm đang dùng không có nơi này (đổi chế độ nguồn): bỏ bài thay vì hỏng cả trang
            }
            Likes liked = likeCounts.getOrDefault(r.id(), Likes.NONE);
            Saves saved = saveCounts.getOrDefault(r.id(), Saves.NONE);
            out.add(new CheckIn(r.id(), authors.get(r.ownerId()), r.ownerId().equals(viewer),
                    new CheckIn.PlaceRef(p.id(), p.name(), p.type().value(), p.address(), p.destinationId(),
                            destinationNames.get(p.destinationId())),
                    refs(photoIds.getOrDefault(r.id(), List.of()), photos), r.story(), r.ratings(), r.costVnd(),
                    r.visibility(), r.isVerified(), r.visitedOn(), liked.count(),
                    commentCounts.getOrDefault(r.id(), 0), saved.count(), liked.likedByViewer(),
                    saved.savedByViewer(), r.version(), r.createdAt(), r.updatedAt(),
                    r.ownerId().equals(viewer) ? r.tripId() : null));
        }
        return out;
    }

    /** Nơi của các bài, theo id nơi; nguồn địa điểm không có ⇒ không có khoá. */
    Map<UUID, Place> placesOf(List<Row> rows) {
        return placesOf(rows, destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name)));
    }

    /** Đọc điểm đến lúc đăng trước; nơi đã chuyển điểm đến thì tìm ở mọi điểm đến. Gồm cả nơi đã ngừng dùng. */
    private Map<UUID, Place> placesOf(List<Row> rows, Map<UUID, String> allDestinations) {
        Map<UUID, Place> found = places.placesById(rows.stream().map(Row::destinationId).distinct().toList());
        return rows.stream().allMatch(r -> found.containsKey(r.placeId())) ? found
                : places.placesById(allDestinations.keySet());
    }

    private static List<MediaRef> refs(List<UUID> ids, Map<UUID, MediaRef> refs) {
        return ids.stream().map(refs::get).filter(Objects::nonNull).toList();
    }

    public record Page(List<CheckIn> items, int limit, int offset, long total) {
    }
}
