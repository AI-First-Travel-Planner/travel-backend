package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.domain.ShareLevel;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository.Row;
import com.aitravelplanner.trip.application.TripService;
import com.aitravelplanner.trip.domain.Trip;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Chia sẻ chuyến ba mức, đổi link (FR-CD-48, TASK-052). Chỉ chủ chuyến; đọc chuyến qua {@link TripService} (rule 03
 * luật 4). Ghi dưới khoá dòng {@code FOR UPDATE}, token chỉ sinh một lần. Log chỉ id; không log lời kể, token.
 */
@Service
public class TripShareService {

    static final int CAPTION_MAX = 300;

    private final SharedTripRepository shares;
    private final TripService trips;
    private final TransactionTemplate tx;
    private final String webBaseUrl;

    public TripShareService(SharedTripRepository shares, TripService trips, TransactionTemplate tx,
                            @Value("${app.community.web-base-url:http://localhost:8080}") String webBaseUrl) {
        this.shares = shares;
        this.trips = trips;
        this.tx = tx;
        this.webBaseUrl = webBaseUrl.endsWith("/") ? webBaseUrl.substring(0, webBaseUrl.length() - 1) : webBaseUrl;
    }

    public TripShare get(AccountRef caller, String tripId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForOwnerRead(caller, tripId);
            return shares.findByTrip(trip.id()).map(this::view).orElseGet(() -> neverShared(trip));
        });
    }

    /**
     * Thay cài đặt chia sẻ. {@code showDates}, {@code showCost} {@code null} ⇒ giữ; {@code captionPresent = false} ⇒
     * giữ lời kể, có mặt mà {@code null} ⇒ xoá. Ghi y hệt cũ ⇒ không đổi cột nào.
     */
    public TripShare replace(AccountRef caller, String tripId, String rawLevel, Boolean showDates, Boolean showCost,
                             boolean captionPresent, String rawCaption) {
        List<FieldErrorItem> errors = new ArrayList<>();
        ShareLevel level = ShareLevel.parse(rawLevel).orElse(null);
        if (level == null) {
            errors.add(fieldError("level"));
        }
        String caption = rawCaption == null ? null : rawCaption.strip();
        if (caption != null && caption.isEmpty()) {
            caption = null;
        }
        if (caption != null && caption.codePointCount(0, caption.length()) > CAPTION_MAX) {
            errors.add(fieldError("caption"));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        String newCaption = caption;
        return tx.execute(s -> {
            // Khoá chia sẻ dòng chuyến: không xen với xoá chuyến hay ghi lịch trình (khoá ngoại, AC-CD-48.5)
            Trip trip = trips.lockForOwnerRead(caller, tripId);
            if (level != ShareLevel.PRIVATE && !trips.hasItinerary(trip.id())) {
                throw new ApiException(ErrorCode.COMMUNITY_TRIP_NOT_SHAREABLE);
            }
            Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            shares.insertPrivateIfAbsent(UuidV7.next(), trip.id(), trip.accountId(), now);
            Row old = shares.lockByTrip(trip.id()).orElseThrow();

            boolean dates = showDates == null ? old.showDates() : showDates;
            boolean cost = showCost == null ? old.showCost() : showCost;
            String cap = captionPresent ? newCaption : old.caption();
            String token = old.linkToken();
            if (level == ShareLevel.PRIVATE) {
                token = null;
            } else if (old.level() == ShareLevel.PRIVATE) {
                token = LinkTokens.next();
            }
            Instant publishedAt = old.publishedAt() == null && level == ShareLevel.PUBLIC ? now : old.publishedAt();

            boolean contentChanged = level != old.level() || dates != old.showDates() || cost != old.showCost()
                    || !Objects.equals(cap, old.caption());
            boolean changed = contentChanged || !Objects.equals(token, old.linkToken())
                    || !Objects.equals(publishedAt, old.publishedAt());
            if (!changed) {
                return view(old);
            }
            if (level == ShareLevel.PRIVATE && old.level() != ShareLevel.PRIVATE) {
                shares.deleteLinkAccess(old.id());
            }
            Row next = new Row(old.id(), old.tripId(), old.ownerId(), level, token, dates, cost, cap, publishedAt,
                    contentChanged ? now : old.contentUpdatedAt(), now);
            shares.update(next);
            return view(next);
        });
    }

    /** Chuyến của mình đang {@code link} hoặc {@code public} (TASK-053), mới cập nhật trước. */
    public SharedTripRepository.Page<SharedTripRepository.ShareRef> listShared(AccountRef caller, int limit,
                                                                              int offset) {
        return tx.execute(s -> shares.pageShared(caller.id(), limit, offset));
    }

    /** Đổi link: token mới, bỏ mọi quyền đã mở bằng link cũ. Không đổi {@code content_updated_at}. */
    public TripShare rotateLink(AccountRef caller, String tripId) {
        return tx.execute(s -> {
            Trip trip = trips.lockForOwnerRead(caller, tripId);
            Row old = shares.lockByTrip(trip.id())
                    .filter(r -> r.level() != ShareLevel.PRIVATE)
                    .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_SHARE_PRIVATE));
            shares.deleteLinkAccess(old.id());
            Row next = new Row(old.id(), old.tripId(), old.ownerId(), old.level(), LinkTokens.next(),
                    old.showDates(), old.showCost(), old.caption(), old.publishedAt(), old.contentUpdatedAt(),
                    Instant.now().truncatedTo(ChronoUnit.MILLIS));
            shares.update(next);
            return view(next);
        });
    }

    private TripShare view(Row r) {
        return new TripShare(r.tripId(), r.id(), r.level(), r.linkToken(),
                r.linkToken() == null ? null : webBaseUrl + ApiPaths.SHARE_LINK_PAGE + "/" + r.linkToken(),
                r.showDates(), r.showCost(), r.caption(), r.publishedAt(), r.updatedAt());
    }

    private static TripShare neverShared(Trip trip) {
        return new TripShare(trip.id(), null, ShareLevel.PRIVATE, null, null, false, false, null, null,
                trip.createdAt());
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    /** {@code TripShare} ({@code community-api.md} §3.3). */
    public record TripShare(UUID tripId, UUID sharedTripId, ShareLevel level, String linkToken, String linkUrl,
                            boolean showDates, boolean showCost, String caption, Instant publishedAt,
                            Instant updatedAt) {
    }
}
