package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tìm người theo một phần tên ({@code community-api.md} v0.5 §2.1, TASK-215). Tên hiển thị nằm ở module account nên so
 * trong bộ nhớ trên mọi hồ sơ công khai; đủ cho vài nghìn người. Không ghi log chữ tìm và tên.
 */
@Service
public class ProfileSearchService {

    static final int MAX_CALLS = 60;
    static final Duration WINDOW = Duration.ofSeconds(60);
    private static final int MIN_LENGTH = 2;
    private static final int MAX_LENGTH = 50;
    /** Từ mức này thì bỏ các tài khoản đã hết cửa sổ khỏi bộ đếm. */
    private static final int SWEEP_ABOVE = 1_000;

    private final CommunityProfileRepository profiles;
    private final CommunityFollowRepository follows;
    private final CommunityAccess access;
    private final AccountService accounts;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Map<UUID, Deque<Instant>> calls = new ConcurrentHashMap<>();

    public ProfileSearchService(CommunityProfileRepository profiles, CommunityFollowRepository follows,
                                CommunityAccess access, AccountService accounts, TransactionTemplate tx, Clock clock) {
        this.profiles = profiles;
        this.follows = follows;
        this.access = access;
        this.accounts = accounts;
        this.tx = tx;
        this.clock = clock;
    }

    public record Page(List<ProfileSummary> items, int limit, int offset, long total) {
    }

    private record Hit(UUID accountId, int rank, boolean connected, String sortName) {
    }

    public Page search(AccountRef caller, String rawQuery, int limit, int offset) {
        String q = query(rawQuery);
        UUID me = caller.id();
        countCall(me);
        return tx.execute(s -> {
            Map<UUID, String> usernames = profiles.searchable(me, q);
            usernames.keySet().removeAll(access.blockedEitherWay(me));
            Map<UUID, String> names = accounts.displayNames(usernames.keySet());
            Set<UUID> connected = follows.connectedWith(me);
            List<Hit> hits = new ArrayList<>();
            usernames.forEach((id, username) -> {
                String name = names.get(id) == null ? "" : SearchText.normalize(names.get(id));
                int rank = rank(q, username == null ? "" : username, name);
                if (rank >= 0) {
                    hits.add(new Hit(id, rank, connected.contains(id), name));
                }
            });
            hits.sort(Comparator.comparingInt(Hit::rank).thenComparing(h -> !h.connected())
                    .thenComparing(Hit::sortName).thenComparing(Hit::accountId));
            List<UUID> page = hits.stream().skip(offset).limit(limit).map(Hit::accountId).toList();
            return new Page(List.copyOf(access.summaries(page, me).values()), limit, offset, hits.size());
        });
    }

    /** 0 đúng cả tên người dùng · 1 bắt đầu bằng · 2 có chứa · -1 không khớp. */
    private static int rank(String q, String username, String name) {
        if (username.equals(q)) {
            return 0;
        }
        if (username.startsWith(q) || name.startsWith(q)) {
            return 1;
        }
        return username.contains(q) || name.contains(q) ? 2 : -1;
    }

    private static String query(String raw) {
        String q = raw == null ? "" : raw.strip();
        q = q.startsWith("@") ? q.substring(1).strip() : q;
        int length = q.codePointCount(0, q.length());
        if (length < MIN_LENGTH || length > MAX_LENGTH || !SearchText.isStorable(q)) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED,
                    Map.of(ApiError.DETAIL_FIELD_ERRORS, List.of(new FieldErrorItem("q",
                            ErrorCode.COMMON_VALIDATION_FAILED.name(), ErrorCode.COMMON_VALIDATION_FAILED.messageVi()))));
        }
        return SearchText.normalize(q);
    }

    /** Đếm trong bộ nhớ: khởi động lại thì đếm lại từ đầu, chấp nhận được (một replica). */
    private void countCall(UUID me) {
        Instant now = clock.instant();
        Instant since = now.minus(WINDOW);
        if (calls.size() > SWEEP_ABOVE) {
            calls.keySet().forEach(id -> calls.computeIfPresent(id,
                    (k, times) -> times.getLast().isAfter(since) ? times : null));
        }
        calls.compute(me, (id, old) -> {
            Deque<Instant> times = old == null ? new ArrayDeque<>() : old;
            while (!times.isEmpty() && !times.getFirst().isAfter(since)) {
                times.removeFirst();
            }
            if (times.size() >= MAX_CALLS) {
                throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(),
                        Math.max(1, Duration.between(now, times.getFirst().plus(WINDOW)).toSeconds() + 1));
            }
            times.addLast(now);
            return times;
        });
    }
}
