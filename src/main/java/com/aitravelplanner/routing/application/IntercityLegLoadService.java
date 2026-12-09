package com.aitravelplanner.routing.application;

import com.aitravelplanner.common.domain.TransportMode;
import com.aitravelplanner.integrations.routes.RouteProfile;
import com.aitravelplanner.integrations.routes.RouteProvider;
import com.aitravelplanner.integrations.routes.RouteResult;
import com.aitravelplanner.integrations.routes.RouteUnavailableException;
import com.aitravelplanner.routing.persistence.IntercityLegStore;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.domain.Destination;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Kiểm và nạp bảng chặng liên tỉnh (TASK-035 FR-T035-2, FR-T035-3). Tệp sai ⇒ không ghi gì. Dòng {@code private_car}
 * còn thiếu trong tệp được tính bằng dịch vụ tuyến ({@code auto} — Vietmap {@code car}) giữa điểm đại diện, một lần lúc
 * nạp (ADR-E05 sửa 09/12/2026 lần 2 S15); chế độ tuyến {@code mock} ⇒ không tính. Bảng sau khi nạp khớp đúng tệp cộng
 * các dòng tính được.
 */
@Service
public class IntercityLegLoadService {

    static final Set<TransportMode> INTERCITY_MODES =
            Set.of(TransportMode.PLANE, TransportMode.TRAIN, TransportMode.COACH, TransportMode.PRIVATE_CAR);
    static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    static final int MAX_SOURCE_NAME = 128;
    static final int MAX_SOURCE_URL = 512;
    static final int MAX_NOTE = 256;

    /** Kết quả nạp. {@code warnings}: cặp {@code private_car} không tính được (bỏ, thiếu dữ liệu). */
    public record LoadResult(int fileRows, int computedRows, int deleted, List<String> warnings) {
    }

    /** Tệp sai; không ghi gì. */
    public static final class LoadRejectedException extends RuntimeException {
        private final transient List<String> issues;

        LoadRejectedException(List<String> issues) {
            super("intercity load rejected: " + issues.size() + " issue(s)");
            this.issues = List.copyOf(issues);
        }

        public List<String> issues() {
            return issues;
        }
    }

    private final DestinationService destinations;
    private final IntercityLegStore store;
    private final RouteProvider routes;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean computeCar;

    public IntercityLegLoadService(DestinationService destinations, IntercityLegStore store, RouteProvider routes,
                                   TransactionTemplate tx, Clock clock,
                                   @Value("${app.integration.routes.mode:mock}") String routesMode) {
        this.destinations = destinations;
        this.store = store;
        this.routes = routes;
        this.tx = tx;
        this.clock = clock;
        this.computeCar = !"mock".equals(routesMode.trim().toLowerCase(Locale.ROOT));
    }

    /** Lỗi của tệp; rỗng = hợp lệ. */
    public List<String> validate(IntercityLegFile file) {
        return check(file, codes()).issues;
    }

    public LoadResult load(IntercityLegFile file) {
        Map<String, UUID> codes = codes();
        Checked checked = check(file, codes);
        if (!checked.issues.isEmpty()) {
            throw new LoadRejectedException(checked.issues);
        }
        Instant fileUpdatedAt = file.checkedOn().atStartOfDay(VIETNAM).toInstant();
        List<IntercityLegStore.Row> rows = new ArrayList<>();
        Set<String> carKeys = new HashSet<>();
        for (IntercityLegFile.Leg l : file.legs()) {
            TransportMode mode = TransportMode.parse(l.mode()).orElseThrow();
            if (mode == TransportMode.PRIVATE_CAR) {
                carKeys.add(l.from() + ">" + l.to());
            }
            rows.add(new IntercityLegStore.Row(codes.get(l.from()), codes.get(l.to()), mode, l.durationMinutes(),
                    l.distanceMeters(), l.sourceName().trim(), blankToNull(l.sourceUrl()), blankToNull(l.note()),
                    fileUpdatedAt));
        }
        int fileRows = rows.size();
        List<String> warnings = new ArrayList<>();
        if (computeCar) {
            Instant now = clock.instant();
            for (IntercityLegFile.Point from : file.representativePoints()) {
                for (IntercityLegFile.Point to : file.representativePoints()) {
                    if (from.destination().equals(to.destination())
                            || carKeys.contains(from.destination() + ">" + to.destination())) {
                        continue;
                    }
                    computeCar(from, to, codes, now, rows, warnings);
                }
            }
        }
        int[] counts = tx.execute(status -> store.replaceAll(rows));
        return new LoadResult(fileRows, rows.size() - fileRows, counts == null ? 0 : counts[0], List.copyOf(warnings));
    }

    private void computeCar(IntercityLegFile.Point from, IntercityLegFile.Point to, Map<String, UUID> codes,
                            Instant now, List<IntercityLegStore.Row> rows, List<String> warnings) {
        String pair = from.destination() + " → " + to.destination();
        RouteResult r;
        try {
            r = routes.route(from.lat(), from.lng(), to.lat(), to.lng(), RouteProfile.AUTO);
        } catch (RouteUnavailableException e) {
            warnings.add(pair + ": dịch vụ tuyến lỗi, bỏ dòng private_car");
            return;
        }
        if (!r.hasDuration() || r.seconds() <= 0) {
            warnings.add(pair + ": không có tuyến ô tô, bỏ dòng private_car");
            return;
        }
        int minutes = (r.seconds() + 59) / 60;
        rows.add(new IntercityLegStore.Row(codes.get(from.destination()), codes.get(to.destination()),
                TransportMode.PRIVATE_CAR, minutes, r.meters(), routes.sourceName(RouteProfile.AUTO), null,
                "Ô tô giữa " + from.name() + " và " + to.name(), now));
    }

    private record Checked(List<String> issues) {
    }

    private static Checked check(IntercityLegFile file, Map<String, UUID> codes) {
        List<String> issues = new ArrayList<>();
        if (file.checkedOn() == null) {
            issues.add("thiếu checkedOn");
        }
        Set<String> points = new HashSet<>();
        for (int i = 0; i < file.representativePoints().size(); i++) {
            IntercityLegFile.Point p = file.representativePoints().get(i);
            String at = "representativePoints[" + i + "]";
            if (p.destination() == null || !codes.containsKey(p.destination())) {
                issues.add(at + ": điểm đến lạ " + p.destination());
            } else if (!points.add(p.destination())) {
                issues.add(at + ": trùng điểm đến " + p.destination());
            }
            if (p.lat() == null || p.lng() == null) {
                issues.add(at + ": thiếu toạ độ");
            }
            if (p.name() == null || p.name().isBlank()) {
                issues.add(at + ": thiếu tên");
            }
        }
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < file.legs().size(); i++) {
            IntercityLegFile.Leg l = file.legs().get(i);
            String at = "legs[" + i + "]";
            boolean fromOk = l.from() != null && codes.containsKey(l.from());
            boolean toOk = l.to() != null && codes.containsKey(l.to());
            if (!fromOk) {
                issues.add(at + ": điểm đi lạ " + l.from());
            }
            if (!toOk) {
                issues.add(at + ": điểm tới lạ " + l.to());
            }
            if (fromOk && toOk && l.from().equals(l.to())) {
                issues.add(at + ": điểm đi trùng điểm tới");
            }
            boolean modeOk = l.mode() != null
                    && TransportMode.parse(l.mode()).filter(INTERCITY_MODES::contains).isPresent();
            if (!modeOk) {
                issues.add(at + ": phương tiện không phải liên tỉnh " + l.mode());
            }
            if (l.durationMinutes() == null || l.durationMinutes() <= 0) {
                issues.add(at + ": durationMinutes phải > 0");
            }
            if (l.distanceMeters() != null && l.distanceMeters() < 0) {
                issues.add(at + ": distanceMeters < 0");
            }
            if (l.sourceName() == null || l.sourceName().isBlank() || l.sourceName().trim().length() > MAX_SOURCE_NAME) {
                issues.add(at + ": sourceName trống hoặc quá " + MAX_SOURCE_NAME + " ký tự");
            }
            if (l.sourceUrl() != null && l.sourceUrl().length() > MAX_SOURCE_URL) {
                issues.add(at + ": sourceUrl quá " + MAX_SOURCE_URL + " ký tự");
            }
            if (l.note() != null && l.note().length() > MAX_NOTE) {
                issues.add(at + ": note quá " + MAX_NOTE + " ký tự");
            }
            if (fromOk && toOk && modeOk && !keys.add(l.from() + ">" + l.to() + ">" + l.mode())) {
                issues.add(at + ": trùng khoá " + l.from() + " → " + l.to() + " " + l.mode());
            }
        }
        return new Checked(issues);
    }

    private Map<String, UUID> codes() {
        Map<String, UUID> codes = new LinkedHashMap<>();
        for (Destination d : destinations.all()) {
            codes.put(d.code(), d.id());
        }
        return codes;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
