package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.place.domain.Place;
import com.aitravelplanner.routing.persistence.RouteCacheStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Tuyến giữa hai địa điểm qua lưu đệm {@code route_cache} rồi {@link RouteProvider} (TASK-030 FR-T030-4, FR-T030-5;
 * ADR-E05 sửa 08/12/2026 S3, S4). Lưu đệm giữ giây thô; hệ số hiệu chỉnh áp khi đổi sang phút. Kết quả ước lượng
 * không lưu (TASK-031 FR-T031-4). Tuyến có nơi người dùng tự thêm không đọc, không ghi lưu đệm (TASK-170 FR-T170-5).
 */
@Service
public class RouteService {

    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);

    private final RouteProvider provider;
    private final RouteCacheStore cache;
    private final Clock clock;
    private final BigDecimal urbanTimeFactor;
    private final Sleeper sleeper;

    /** Chờ trước khi hỏi lại nguồn tuyến (BUG-014); thay được trong test. */
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    @Autowired
    public RouteService(RouteProvider provider, RouteCacheStore cache, Clock clock,
                        @Value("${app.routing.urban-time-factor:1.5}") BigDecimal urbanTimeFactor) {
        this(provider, cache, clock, urbanTimeFactor, Thread::sleep);
    }

    RouteService(RouteProvider provider, RouteCacheStore cache, Clock clock, BigDecimal urbanTimeFactor,
                 Sleeper sleeper) {
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
        this.provider = provider;
        this.cache = cache;
        this.clock = clock;
        this.urbanTimeFactor = Objects.requireNonNull(urbanTimeFactor, "urbanTimeFactor");
        if (urbanTimeFactor.signum() <= 0) {
            throw new IllegalArgumentException("app.routing.urban-time-factor must be > 0");
        }
    }

    /**
     * Tuyến thô; cả hai địa điểm phải có toạ độ. Có trong lưu đệm (cùng phiên bản dữ liệu, cùng toạ độ) ⇒ không gọi
     * dịch vụ. Lỗi dịch vụ không được lưu.
     *
     * @throws RouteUnavailableException khi dịch vụ không trả lời được
     */
    public RouteResult route(Place from, Place to, RouteProfile profile) {
        return route(from, to, profile, () -> { });
    }

    /** Như trên; {@code beforeProvider} chạy ngay trước khi hỏi nhà cung cấp, không chạy khi có trong lưu đệm. */
    RouteResult route(Place from, Place to, RouteProfile profile, Runnable beforeProvider) {
        Place.Coordinates a = Objects.requireNonNull(from.coordinates(), "from.coordinates");
        Place.Coordinates b = Objects.requireNonNull(to.coordinates(), "to.coordinates");
        String version = provider.dataVersion(profile);
        Optional<RouteResult> saved = saved(from, to, profile);
        if (saved.isPresent()) {
            return saved.get();
        }
        beforeProvider.run();
        RouteResult result = provider.route(a.lat(), a.lng(), b.lat(), b.lng(), profile);
        if (result.status() == RouteResult.Status.ESTIMATED || hasCustom(from, to)) {
            return result;
        }
        cache.save(from.id(), to.id(), profile, version, new RouteCacheStore.Entry(a.lat().doubleValue(),
                a.lng().doubleValue(), b.lat().doubleValue(), b.lng().doubleValue(), result), clock.instant());
        return result;
    }

    /** Tuyến trong lưu đệm, không hỏi nhà cung cấp; rỗng khi chưa có hoặc địa điểm đã đổi toạ độ. */
    Optional<RouteResult> saved(Place from, Place to, RouteProfile profile) {
        if (hasCustom(from, to)) {
            return Optional.empty();
        }
        return cache.find(from.id(), to.id(), profile, provider.dataVersion(profile))
                .filter(e -> sameCoordinates(e, from.coordinates(), to.coordinates()))
                .map(RouteCacheStore.Entry::result);
    }

    /** Chờ trước khi hỏi lại; {@code false} khi luồng bị ngắt, lúc đó không hỏi nữa. */
    boolean pause(long millis) {
        try {
            sleeper.sleep(millis);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    long nowMillis() {
        return clock.millis();
    }

    /** Phút hiển thị và xếp giờ: ô tô, xe máy nhân hệ số (S3); đi bộ không nhân. Làm tròn lên phút. */
    public int minutes(int seconds, RouteProfile profile) {
        BigDecimal s = BigDecimal.valueOf(seconds);
        if (profile != RouteProfile.PEDESTRIAN) {
            s = s.multiply(urbanTimeFactor);
        }
        return s.divide(SIXTY, 0, RoundingMode.CEILING).intValueExact();
    }

    /** Phiên bản dữ liệu của nguồn phục vụ {@code profile}; khác nhau ⇒ nguồn khác nhau (TASK-031 §6). */
    public String dataVersion(RouteProfile profile) {
        return provider.dataVersion(profile);
    }

    /** {@code Leg.source.name} theo nguồn của profile (TASK-031 FR-T031-6). */
    public String sourceName(RouteProfile profile) {
        return provider.sourceName(profile);
    }

    public Instant sourceUpdatedAt(RouteProfile profile) {
        return provider.sourceUpdatedAt(profile);
    }

    /** Bộ tính chặng cho một job tạo phương án, theo phương tiện hiệu lực của chuyến đi (FR-T030-6). */
    public JobRoutes forJob(TransportMode effectiveMode) {
        return new JobRoutes(this, effectiveMode);
    }

    private static boolean hasCustom(Place from, Place to) {
        return from.origin().isCustom() || to.origin().isCustom();
    }

    private static boolean sameCoordinates(RouteCacheStore.Entry e, Place.Coordinates a, Place.Coordinates b) {
        return e.fromLat() == a.lat().doubleValue() && e.fromLng() == a.lng().doubleValue()
                && e.toLat() == b.lat().doubleValue() && e.toLng() == b.lng().doubleValue();
    }
}
