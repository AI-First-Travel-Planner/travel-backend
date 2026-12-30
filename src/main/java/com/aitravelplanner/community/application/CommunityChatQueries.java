package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.community.application.SharedTripMapper.DestinationRef;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.PostCard;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CheckInRepository;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.community.persistence.SavedPlaceRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Truy vấn cộng đồng mà module {@code chat} cần (TASK-193, TASK-194): chặn, người, nơi đã lưu, bài. Module trò chuyện
 * không đọc bảng cộng đồng trực tiếp (rule 03 luật 4).
 */
@Component
public class CommunityChatQueries {

    private final CommunityAccess access;
    private final CommunityFollowRepository follows;
    private final CommunityProfileRepository profiles;
    private final AccountService accounts;
    private final SavedPlaceRepository savedPlaces;
    private final CheckInRepository checkInRows;
    private final SharedTripRepository sharedTripRows;
    private final CheckInQueryService checkIns;
    private final SharedTripQueryService sharedTrips;
    private final TransactionTemplate tx;

    public CommunityChatQueries(CommunityAccess access, CommunityFollowRepository follows,
                                CommunityProfileRepository profiles, AccountService accounts,
                                SavedPlaceRepository savedPlaces, CheckInRepository checkInRows,
                                SharedTripRepository sharedTripRows, CheckInQueryService checkIns,
                                SharedTripQueryService sharedTrips, TransactionTemplate tx) {
        this.access = access;
        this.follows = follows;
        this.profiles = profiles;
        this.accounts = accounts;
        this.savedPlaces = savedPlaces;
        this.checkInRows = checkInRows;
        this.sharedTripRows = sharedTripRows;
        this.checkIns = checkIns;
        this.sharedTrips = sharedTrips;
        this.tx = tx;
    }

    /**
     * Người trong {@code to} còn tài khoản và không chặn nhau với {@code from} (R-12.1). Gọi trong giao dịch sẽ ghi:
     * tài khoản của họ được giữ tới hết giao dịch, nên không ai biến mất giữa lúc kiểm và lúc ghi.
     */
    public Set<UUID> reachable(UUID from, Collection<UUID> to) {
        return tx.execute(s -> {
            Set<UUID> found = accounts.holdExisting(to);
            Set<UUID> blocked = access.blockedEitherWay(from);
            return found.stream().filter(id -> !blocked.contains(id)).collect(Collectors.toSet());
        });
    }

    /** Mọi người {@code viewer} chặn hoặc đã chặn {@code viewer}. */
    public Set<UUID> blockedEitherWay(UUID viewer) {
        return tx.execute(s -> access.blockedEitherWay(viewer));
    }

    /** {@code ProfileSummary} theo lô, {@code isFollowing} theo {@code viewer}; không lọc chặn. */
    public Map<UUID, ProfileSummary> summaries(Collection<UUID> accountIds, UUID viewer) {
        return tx.execute(s -> access.summaries(accountIds, viewer));
    }

    /** Người {@code account} theo dõi và người theo dõi {@code account}; không lọc chặn. */
    public Set<UUID> connectedWith(UUID account) {
        return tx.execute(s -> follows.connectedWith(account));
    }

    /**
     * Người trong {@code accountIds} có tên hiển thị hoặc tên người dùng chứa {@code q} (không phân biệt hoa thường,
     * dấu), xếp theo tên, chưa đặt tên xếp cuối. {@code q} {@code null} ⇒ mọi người.
     */
    public List<UUID> byName(Collection<UUID> accountIds, String q) {
        if (accountIds.isEmpty()) {
            return List.of();
        }
        String needle = q == null ? "" : SearchText.normalize(q);
        return tx.execute(s -> {
            Map<UUID, String> names = accounts.displayNames(accountIds);
            Map<UUID, String> usernames = new HashMap<>();
            for (CommunityProfile p : profiles.findAll(accountIds)) {
                usernames.put(p.accountId(), p.username());
            }
            return accountIds.stream().distinct()
                    .filter(id -> contains(names.get(id), needle) || contains(usernames.get(id), needle)
                            || needle.isEmpty())
                    .sorted(Comparator.comparing((UUID id) -> normalized(names.get(id)),
                            Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(Comparator.naturalOrder()))
                    .toList();
        });
    }

    private static boolean contains(String name, String needle) {
        return name != null && SearchText.normalize(name).contains(needle);
    }

    private static String normalized(String name) {
        return name == null ? null : SearchText.normalize(name);
    }

    public boolean hasSavedPlace(UUID account, UUID placeId) {
        return Boolean.TRUE.equals(tx.execute(s -> savedPlaces.exists(account, placeId)));
    }

    /** Bài trong {@code postIds} mà {@code viewer} xem được, cả hai loại; không xem được ⇒ không có khoá. */
    public Map<UUID, PostCard> postCards(Collection<UUID> postIds, UUID viewer) {
        if (postIds.isEmpty()) {
            return Map.of();
        }
        return tx.execute(s -> {
            Map<UUID, PostCard> out = new HashMap<>();
            checkIns.assemble(checkInRows.findVisible(postIds, viewer), viewer).forEach(c -> out.put(c.id(),
                    new PostCard(c.id(), PostKind.CHECK_IN.value(), c.place().name(),
                            c.photos().stream().findFirst().orElse(null), c.author())));
            sharedTrips.assembleList(sharedTripRows.findVisible(postIds, viewer), viewer).forEach(t -> out.put(t.id(),
                    new PostCard(t.id(), PostKind.SHARED_TRIP.value(),
                            t.destinations().stream().map(DestinationRef::name).collect(Collectors.joining(", ")),
                            null, t.author())));
            return out;
        });
    }
}
