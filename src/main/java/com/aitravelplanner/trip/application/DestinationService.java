package com.aitravelplanner.trip.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.text.TextFold;
import com.aitravelplanner.common.time.ClockConfig;
import com.aitravelplanner.integrations.geocoding.GeocodedPlace;
import com.aitravelplanner.integrations.geocoding.GeocodingClient;
import com.aitravelplanner.integrations.geocoding.GeocodingException;
import com.aitravelplanner.integrations.geocoding.MockGeocodingClient;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.persistence.DestinationEntity;
import com.aitravelplanner.trip.persistence.DestinationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Danh mục điểm đến (FR-BE-14). Khi {@code INTEGRATION_MAPS=mock} (hoặc không có từ khoá {@code q}):
 * đọc trực tiếp từ Database. Khi {@code INTEGRATION_MAPS=real} và có {@code q}: gọi Mapbox Geocoding v6,
 * giữ nguyên bản ghi DB nếu trùng tên, hoặc lưu thêm điểm đến mới vào bảng {@code destination}.
 * Module khác cần danh mục gọi qua service này (rule 03 luật 4).
 */
@Service
public class DestinationService {

    static final int MAX_MAPBOX_LIMIT = 10;
    private static final int MAX_CODE_LENGTH = 16;
    private static final int MAX_NAME_LENGTH = 64;

    private final DestinationRepository repository;
    private final GeocodingClient geocodingClient;
    private final TransactionTemplate tx;
    private final String mapsMode;
    private final Object syncLock = new Object();

    public DestinationService(DestinationRepository repository) {
        this(repository, new MockGeocodingClient(), null, "mock");
    }

    @Autowired
    public DestinationService(DestinationRepository repository,
                              GeocodingClient geocodingClient,
                              TransactionTemplate tx,
                              @Value("${app.integration.maps.mode:${INTEGRATION_MAPS:mock}}") String mapsMode) {
        this.repository = repository;
        this.geocodingClient = geocodingClient;
        this.tx = tx;
        this.mapsMode = mapsMode;
    }

    /** Toàn bộ danh mục theo thứ tự cố định ({@code trip-api.md} §2.1). */
    @Transactional(readOnly = true)
    public List<Destination> all() {
        return repository.findAllByOrderBySortOrderAsc().stream().map(DestinationEntity::toDomain).toList();
    }

    public record Page(List<Destination> items, int limit, int offset, long total) {
    }

    /** Danh mục đọc từ Database, cắt trang trong bộ nhớ. {@code offset} vượt tổng ⇒ trang rỗng. */
    @Transactional(readOnly = true)
    public Page page(int limit, int offset) {
        List<Destination> all = all();
        return slice(all, limit, offset);
    }

    /**
     * Lấy danh sách điểm đến có xét điều kiện {@code INTEGRATION_MAPS}:
     * <ul>
     *   <li>Không có {@code q} (trống) hoặc {@code INTEGRATION_MAPS=mock}: đọc từ Database (lọc theo {@code q} nếu có).</li>
     *   <li>{@code INTEGRATION_MAPS=real} và có {@code q}: gọi Mapbox Geocoding v6 rồi đồng bộ với bảng {@code destination}.</li>
     * </ul>
     */
    public Page page(String query, int limit, int offset) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return page(limit, offset);
        }
        if (!isRealMapsMode()) {
            List<Destination> matched = all().stream().filter(d -> matchesQuery(d, q)).toList();
            return slice(matched, limit, offset);
        }
        int fetchLimit = Math.min(MAX_MAPBOX_LIMIT,
                Math.max(1, offset >= MAX_MAPBOX_LIMIT ? MAX_MAPBOX_LIMIT : offset + limit));
        List<GeocodedPlace> remote;
        try {
            remote = geocodingClient.search(q, fetchLimit);
        } catch (GeocodingException e) {
            throw new ApiException(ErrorCode.COMMON_SERVICE_UNAVAILABLE);
        }
        List<Destination> resolved = syncWithDatabase(remote);
        return slice(resolved, limit, offset);
    }

    private boolean isRealMapsMode() {
        return "real".equalsIgnoreCase(mapsMode == null ? "" : mapsMode.trim());
    }

    private List<Destination> syncWithDatabase(List<GeocodedPlace> remote) {
        synchronized (syncLock) {
            if (tx != null) {
                return tx.execute(status -> upsertFromRemote(remote));
            }
            return upsertFromRemote(remote);
        }
    }

    private List<Destination> upsertFromRemote(List<GeocodedPlace> remote) {
        List<DestinationEntity> existing = repository.findAllByOrderBySortOrderAsc();
        Map<String, DestinationEntity> byKey = new LinkedHashMap<>();
        Set<String> usedCodes = new HashSet<>();
        int maxSortOrder = 0;

        for (DestinationEntity e : existing) {
            Destination d = e.toDomain();
            usedCodes.add(d.code());
            if (e.getSortOrder() != null && e.getSortOrder() > maxSortOrder) {
                maxSortOrder = e.getSortOrder();
            }
            byKey.putIfAbsent(normalizeKey(d.name()), e);
            byKey.putIfAbsent(normalizeKey(d.code().replace('_', ' ')), e);
            if ("tp_hcm".equals(d.code())) {
                byKey.putIfAbsent("hcm", e);
            }
        }

        int nextSortOrder = maxSortOrder + 1;
        Set<UUID> seenIds = new LinkedHashSet<>();
        List<Destination> resolved = new ArrayList<>();

        for (GeocodedPlace place : remote) {
            if (place == null || place.name() == null) {
                continue;
            }
            String key = normalizeKey(place.name());
            if (key.isEmpty()) {
                continue;
            }
            DestinationEntity match = byKey.get(key);
            if (match == null) {
                String code = uniqueCode(key, usedCodes);
                String cleanName = truncate(place.name().trim(), MAX_NAME_LENGTH);
                match = repository.saveAndFlush(DestinationEntity.create(
                        UuidV7.next(), code, cleanName, ClockConfig.BUSINESS_ZONE.getId(), nextSortOrder++));
                usedCodes.add(code);
                byKey.put(key, match);
            }
            Destination domain = match.toDomain();
            if (seenIds.add(domain.id())) {
                resolved.add(domain);
            }
        }
        return List.copyOf(resolved);
    }

    private static Page slice(List<Destination> items, int limit, int offset) {
        int from = Math.min(offset, items.size());
        int to = Math.min(from + limit, items.size());
        return new Page(items.subList(from, to), limit, offset, items.size());
    }

    private static boolean matchesQuery(Destination d, String q) {
        return TextFold.contains(d.name(), q)
                || TextFold.contains(d.code().replace('_', ' '), q)
                || ("tp_hcm".equals(d.code())
                        && (TextFold.contains("Thành phố Hồ Chí Minh", q) || TextFold.contains("Sài Gòn", q)));
    }

    static String normalizeKey(String raw) {
        String folded = TextFold.fold(raw);
        if (folded.startsWith("thanh pho ")) {
            folded = folded.substring("thanh pho ".length()).trim();
        } else if (folded.startsWith("tp ")) {
            folded = folded.substring("tp ".length()).trim();
        }
        return switch (folded) {
            case "ho chi minh", "ho chi minh city", "tp hcm", "tphcm", "sai gon" -> "hcm";
            default -> folded;
        };
    }

    static String uniqueCode(String normalizedKey, Set<String> usedCodes) {
        String base = normalizedKey.replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty()) {
            base = "dest";
        }
        String candidate = trimCode(base, MAX_CODE_LENGTH);
        if (!usedCodes.contains(candidate)) {
            return candidate;
        }
        for (int i = 2; ; i++) {
            String suffix = "_" + i;
            String prefix = trimCode(base, MAX_CODE_LENGTH - suffix.length());
            String next = prefix.isEmpty() ? "d" + suffix : prefix + suffix;
            if (!usedCodes.contains(next)) {
                return next;
            }
        }
    }

    private static String trimCode(String code, int maxLen) {
        if (maxLen <= 0) {
            return "";
        }
        String trimmed = code.length() > maxLen ? code.substring(0, maxLen) : code;
        return trimmed.replaceAll("_+$", "");
    }

    private static String truncate(String value, int maxLen) {
        return value.length() > maxLen ? value.substring(0, maxLen).trim() : value;
    }
}
