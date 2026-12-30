package com.aitravelplanner.routing.application;

import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.place.domain.Place.PlaceType;
import com.aitravelplanner.place.domain.PlaceOrigin;
import com.aitravelplanner.routing.persistence.RouteCacheStore;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Bộ giả dùng chung cho test TASK-030: nhà cung cấp tuyến đếm số lần gọi, lưu đệm trong bộ nhớ. */
public final class RoutingFakes {

    private RoutingFakes() {
    }

    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-08T10:00:00Z"), ZoneOffset.UTC);

    /** Trả kết quả theo hàm; {@code null} từ hàm ⇒ ném {@link RouteUnavailableException}. */
    public static final class CountingProvider implements RouteProvider {
        public final List<RouteProfile> calls = new ArrayList<>();
        public Function<RouteProfile, RouteResult> answer;
        public String version = "v1";
        /** Khác {@code null} ⇒ phiên bản dữ liệu theo profile (giả lập nhiều nguồn, TASK-031). */
        public Function<RouteProfile, String> versionOf;

        public CountingProvider(Function<RouteProfile, RouteResult> answer) {
            this.answer = answer;
        }

        @Override
        public RouteResult route(BigDecimal fromLat, BigDecimal fromLng, BigDecimal toLat, BigDecimal toLng,
                                 RouteProfile profile) {
            calls.add(profile);
            RouteResult r = answer.apply(profile);
            if (r == null) {
                throw new RouteUnavailableException("down");
            }
            return r;
        }

        @Override
        public String dataVersion() {
            return version;
        }

        @Override
        public String dataVersion(RouteProfile profile) {
            return versionOf == null ? version : versionOf.apply(profile);
        }

        @Override
        public Instant sourceUpdatedAt() {
            return Instant.parse("2026-12-01T20:58:13Z");
        }
    }

    /** {@link RouteCacheStore} trong bộ nhớ. */
    public static final class MemoryCache extends RouteCacheStore {
        public final Map<List<Object>, Entry> rows = new HashMap<>();

        public MemoryCache() {
            super(null);
        }

        @Override
        public Optional<Entry> find(UUID from, UUID to, RouteProfile profile, String version) {
            return Optional.ofNullable(rows.get(List.of(from, to, profile, version)));
        }

        @Override
        public void save(UUID from, UUID to, RouteProfile profile, String version, Entry entry, Instant now) {
            rows.put(List.of(from, to, profile, version), entry);
        }
    }

    /** Không chờ thật giữa hai lần hỏi (BUG-014). */
    public static RouteService service(RouteProvider provider) {
        return service(provider, new MemoryCache(), CLOCK);
    }

    static RouteService service(RouteProvider provider, RouteCacheStore cache, Clock clock) {
        return new RouteService(provider, cache, clock, new BigDecimal("1.5"), millis -> { });
    }

    public static Place place(int n, String lat, String lng) {
        UUID id = new UUID(0x0190_0000_0000_7000L, 0x8000_0000_00f0_0000L + n);
        Place.Coordinates c = lat == null ? null : new Place.Coordinates(new BigDecimal(lat), new BigDecimal(lng));
        return new Place(id, UUID.fromString("01900000-0000-7000-8000-000000000001"), PlaceType.ATTRACTION,
                "P" + n, c, List.of(), null, null, null, null, null, null, null, "test", Instant.EPOCH);
    }

    /** Nơi người dùng ghim trên bản đồ (TASK-170). */
    public static Place pinned(int n, String lat, String lng) {
        Place p = place(n, lat, lng);
        return new Place(p.id(), p.destinationId(), p.type(), p.name(), p.coordinates(), p.interestTags(), p.dishes(),
                p.openingHours(), p.visitDuration(), p.price(), p.rating(), p.ratingCount(), p.providerUrl(), p.source(),
                p.updatedAt(), null, null, null, null, null, List.of(),
                lat == null ? PlaceOrigin.USER_MANUAL : PlaceOrigin.USER_PINNED);
    }
}
