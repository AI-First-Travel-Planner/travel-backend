package com.aitravelplanner.itinerary.application;

import com.aitravelplanner.itinerary.persistence.PlaceEntity;
import com.aitravelplanner.itinerary.persistence.PlaceRepository;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.text.TextFold;
import com.aitravelplanner.integrations.images.ImageInfo;
import com.aitravelplanner.integrations.placedata.ExternalPlace;
import com.aitravelplanner.itinerary.persistence.PlaceImageEntity;
import com.aitravelplanner.itinerary.persistence.PlaceImageRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service("itineraryPlaceService")
@RequiredArgsConstructor
public class PlaceService {
    private final PlaceRepository placeRepository;
    private final PlaceImageRepository placeImageRepository;

    @Transactional
    public PlaceEntity createPlace(UUID destinationId, String name, String type, String address, BigDecimal latitude, BigDecimal longitude) {
        if (name == null || name.isEmpty() || destinationId == null)
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED);
        
        PlaceEntity place = PlaceEntity.builder()
            .id(UUID.randomUUID())
            .destinationId(destinationId)
            .name(name)
            .type(type)
            .address(address)
            .latitude(latitude)
            .longitude(longitude)
            .status("ACTIVE")
            .createdAt(LocalDateTime.now())
            .updatedAt(LocalDateTime.now())
            .build();
        return placeRepository.save(place);
    }

    @Transactional(readOnly = true)
    public PlaceEntity getPlace(UUID id) {
        return placeRepository.findById(id)
            .orElseThrow(() -> new ApiException(ErrorCode.PLACE_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public Page<PlaceEntity> getDestinationPlaces(UUID destinationId, String type, Pageable pageable) {
        return placeRepository.findByDestinationIdAndStatusOrderByNameAsc(destinationId, "ACTIVE", pageable);
    }

    @Transactional(readOnly = true)
    public List<PlaceEntity> listActivePlaces(Collection<UUID> destinationIds) {
        if (destinationIds.isEmpty()) return List.of();
        return placeRepository.findByDestinationIdInAndStatusOrderByNameAsc(destinationIds, "ACTIVE");
    }

    /** Địa điểm đang hoạt động theo loại, điểm cao trước — dùng cho gợi ý. */
    @Transactional(readOnly = true)
    public Page<PlaceEntity> topPlacesByTypes(UUID destinationId, Collection<String> types, Pageable pageable) {
        return placeRepository.findByDestinationIdAndTypeInAndStatusOrderByRatingDesc(destinationId, types, "ACTIVE", pageable);
    }

    /** Loại địa điểm được đưa vào lịch trình (không gồm sân bay, bến xe, chỗ ở). */
    public static final java.util.Set<String> PLANNABLE_TYPES = java.util.Set.of("ATTRACTION", "ACTIVITY", "RESTAURANT");

    /** Địa điểm đang hoạt động, đúng loại lập lịch — nguồn duy nhất cấp cho AI (rule 07). */
    @Transactional(readOnly = true)
    public List<PlaceEntity> listPlannablePlaces(Collection<UUID> destinationIds) {
        return listActivePlaces(destinationIds).stream().filter(p -> PLANNABLE_TYPES.contains(p.getType())).toList();
    }

    /**
     * Giá lựa chọn lưu trú xếp đầu (theo đánh giá, rồi tên) của chuyến một điểm đến (AC-F22.4). Nhiều điểm đến chưa có
     * cách chia đêm theo từng điểm ⇒ {@code null}, không đoán. Lựa chọn 1 thiếu giá ⇒ {@code null}, không lấy lựa chọn 2.
     */
    @Transactional(readOnly = true)
    public Long topLodgingPrice(List<UUID> destinationIds) {
        if (destinationIds.size() != 1) {
            return null;
        }
        return placeRepository.findByDestinationIdAndTypeInAndStatusOrderByRatingDesc(destinationIds.get(0),
                        List.of("ACCOMMODATION"), "ACTIVE", org.springframework.data.domain.PageRequest.of(0, 50))
                .getContent().stream()
                .min(java.util.Comparator.comparing(PlaceEntity::getRating,
                                java.util.Comparator.nullsLast(java.util.Comparator.<java.math.BigDecimal>reverseOrder()))
                        .thenComparing(PlaceEntity::getName))
                .map(PlaceEntity::getEstimatedCost)
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public List<PlaceEntity> getPlaces(Collection<UUID> ids) {
        return placeRepository.findAllById(ids);
    }

    @Transactional(readOnly = true)
    public Optional<PlaceEntity> findByGooglePlaceId(String googlePlaceId) {
        return placeRepository.findByGooglePlaceId(googlePlaceId);
    }

    @Transactional
    public PlaceEntity updatePlace(UUID id, String name, String address, BigDecimal latitude, BigDecimal longitude, Long estimatedCost) {
        PlaceEntity place = getPlace(id);
        if (name != null && !name.isEmpty()) place.setName(name);
        if (address != null) place.setAddress(address);
        if (latitude != null) place.setLatitude(latitude);
        if (longitude != null) place.setLongitude(longitude);
        if (estimatedCost != null) place.setEstimatedCost(estimatedCost);
        place.setUpdatedAt(LocalDateTime.now());
        return placeRepository.save(place);
    }

    @Transactional
    public void deactivatePlace(UUID id) {
        PlaceEntity place = getPlace(id);
        place.setStatus("INACTIVE");
        place.setUpdatedAt(LocalDateTime.now());
        placeRepository.save(place);
    }

    /** Địa điểm + khoảng cách (mét, làm tròn) tới toạ độ người dùng gửi. */
    public record NearbyPlace(PlaceEntity place, int distanceMeters) {
    }

    /**
     * Địa điểm ACTIVE trong bán kính, gần trước; {@code destinationIds} null ⇒ mọi điểm đến.
     * Toạ độ chỉ dùng trong lần gọi này — không lưu, không log (rule 04).
     */
    @Transactional(readOnly = true)
    public List<NearbyPlace> findNearby(double lat, double lng, double radiusMeters, int limit,
                                        Collection<UUID> destinationIds) {
        if (destinationIds != null && destinationIds.isEmpty()) {
            return List.of();
        }
        List<PlaceRepository.NearbyRow> rows = destinationIds == null
                ? placeRepository.findNearby(lat, lng, radiusMeters, limit)
                : placeRepository.findNearbyInDestinations(lat, lng, radiusMeters, limit, destinationIds);
        java.util.Map<UUID, PlaceEntity> byId = placeRepository.findAllById(
                        rows.stream().map(PlaceRepository.NearbyRow::getId).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(PlaceEntity::getId, p -> p));
        return rows.stream()
                .filter(r -> byId.containsKey(r.getId()))
                .map(r -> new NearbyPlace(byId.get(r.getId()), (int) Math.round(r.getDistanceMeters())))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<PlaceEntity> searchPlacesByType(String type, Pageable pageable) {
        return placeRepository.findByTypeOrderByRatingDesc(type, pageable);
    }

    /** Số địa điểm ACTIVE lập lịch được, theo loại + nhóm. */
    public record PlaceTagCount(String type, String category, long count) {
    }

    /** Địa điểm lập lịch được của từng điểm đến, gom theo loại + nhóm (gợi ý điểm đến, đếm place). */
    @Transactional(readOnly = true)
    public Map<UUID, List<PlaceTagCount>> plannableTagCounts(Collection<UUID> destinationIds) {
        if (destinationIds == null || destinationIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<PlaceTagCount>> out = new HashMap<>();
        for (PlaceRepository.TagCountRow row : placeRepository.countActiveByTag(destinationIds, PLANNABLE_TYPES)) {
            out.computeIfAbsent(row.getDestinationId(), k -> new ArrayList<>())
                    .add(new PlaceTagCount(row.getType(), row.getCategory(), row.getPlaceCount()));
        }
        return out;
    }

    public record ImportResult(int inserted, int updated, int skipped) {
    }

    /** {@code place.data_source} của adapter mock (ADR-E07). */
    public static final String MOCK_SOURCE = "mock";
    /** {@code place.data_source} của dữ liệu mẫu V6 (giá, toạ độ xấp xỉ). */
    public static final String SEED_SOURCE = "seed";
    /** Nguồn không phải dữ liệu thật — bị thay khi có nguồn thật. */
    public static final java.util.Set<String> STAND_IN_SOURCES = java.util.Set.of(MOCK_SOURCE, SEED_SOURCE);

    /** Điểm đến có place ACTIVE của một nguồn chưa có độ nổi bật ⇒ cần nạp lại một lần để chấm điểm đủ. */
    @Transactional(readOnly = true)
    public List<UUID> destinationsWithUnscoredPlacesFrom(String dataSource) {
        return placeRepository.findDestinationIdsWithUnscoredSource(dataSource);
    }

    /** Điểm đến còn place ACTIVE của một nguồn. */
    @Transactional(readOnly = true)
    public List<UUID> destinationsWithActivePlacesFrom(String dataSource) {
        return placeRepository.findDestinationIdsWithActiveSource(dataSource);
    }

    /** Tắt (INACTIVE, không xoá) place ACTIVE của một nguồn trong một điểm đến. */
    @Transactional
    public int deactivateFromSource(UUID destinationId, String dataSource) {
        return placeRepository.deactivateBySource(destinationId, dataSource, LocalDateTime.now());
    }

    /** {@code sourceRef → id} của place một nguồn trong một điểm đến. */
    @Transactional(readOnly = true)
    public Map<String, UUID> idsBySourceRef(UUID destinationId, String dataSource) {
        Map<String, UUID> out = new HashMap<>();
        for (PlaceEntity p : placeRepository.findByDestinationId(destinationId)) {
            if (dataSource.equals(p.getDataSource()) && p.getSourceRef() != null) {
                out.put(p.getSourceRef(), p.getId());
            }
        }
        return out;
    }

    /** Thay ảnh của một nguồn ảnh cho các place (xoá ảnh cũ cùng nguồn rồi ghi mới), một transaction. */
    @Transactional
    public void replaceImages(String imageSource, Map<UUID, ImageInfo> images) {
        if (images.isEmpty()) {
            return;
        }
        placeImageRepository.deleteByPlaceIdInAndSource(images.keySet(), imageSource);
        LocalDateTime now = LocalDateTime.now();
        List<PlaceImageEntity> rows = new ArrayList<>();
        images.forEach((placeId, info) -> rows.add(PlaceImageEntity.builder()
                .id(UuidV7.next())
                .placeId(placeId)
                .imageUrl(info.url())
                .source(imageSource)
                .sourceUrl(info.sourceUrl())
                .author(info.author())
                .license(info.license())
                .licenseUrl(info.licenseUrl())
                .createdAt(now)
                .build()));
        placeImageRepository.saveAll(rows);
    }

    /** Ảnh đầu tiên của từng place (place không có ảnh ⇒ không có trong map). */
    @Transactional(readOnly = true)
    public Map<UUID, PlaceImageEntity> primaryImages(Collection<UUID> placeIds) {
        if (placeIds == null || placeIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, PlaceImageEntity> out = new HashMap<>();
        for (PlaceImageEntity img : placeImageRepository.findByPlaceIdInOrderByCreatedAtAsc(placeIds)) {
            out.putIfAbsent(img.getPlaceId(), img);
        }
        return out;
    }

    /**
     * Ghi địa điểm của nguồn ngoài vào một điểm đến trong một transaction. Cùng {@code dataSource + sourceRef} ⇒ cập
     * nhật dòng cũ; trùng tên (bỏ dấu) với địa điểm của nguồn khác (dữ liệu mẫu, người dùng) ⇒ bỏ qua, không tạo trùng.
     * Không đụng {@code rating}, {@code avg_visit_minutes} — nguồn không có thì để {@code null} (thiếu ≠ 0).
     * Nguồn thật ⇒ tắt place {@code mock} còn lại của điểm đến (journal 2026-11-04-images-wikimedia-mock-replace).
     */
    @Transactional
    public ImportResult upsertExternal(UUID destinationId, String dataSource, List<ExternalPlace> places) {
        LocalDateTime now = LocalDateTime.now();
        if (!STAND_IN_SOURCES.contains(dataSource)) {
            // Nguồn thật ⇒ tắt dữ liệu thay thế (mock, mẫu V6 xấp xỉ) — journal 2026-11-04-no-mock-criteria-planner
            for (String standIn : STAND_IN_SOURCES) {
                placeRepository.deactivateBySource(destinationId, standIn, now);
            }
        }
        List<PlaceEntity> existing = placeRepository.findByDestinationId(destinationId);
        Map<String, PlaceEntity> sameSource = new HashMap<>();
        Set<String> otherNames = new HashSet<>();
        for (PlaceEntity p : existing) {
            if (dataSource.equals(p.getDataSource()) && p.getSourceRef() != null) {
                sameSource.put(p.getSourceRef(), p);
            } else if ("ACTIVE".equals(p.getStatus())) {
                otherNames.add(TextFold.fold(p.getName()));
            }
        }
        List<PlaceEntity> toSave = new ArrayList<>();
        int inserted = 0;
        int updated = 0;
        int skipped = 0;
        for (ExternalPlace ext : places) {
            PlaceEntity row = sameSource.get(ext.sourceRef());
            if (row != null) {
                updated++;
            } else if (otherNames.contains(TextFold.fold(ext.name()))) {
                skipped++;
                continue;
            } else {
                row = PlaceEntity.builder()
                        .id(UuidV7.next())
                        .destinationId(destinationId)
                        .dataSource(dataSource)
                        .sourceRef(ext.sourceRef())
                        .status("ACTIVE")
                        .createdAt(now)
                        .build();
                sameSource.put(ext.sourceRef(), row);
                inserted++;
            }
            row.setName(ext.name());
            row.setType(ext.type());
            row.setCategory(ext.category());
            row.setAddress(ext.address());
            row.setLatitude(ext.latitude());
            row.setLongitude(ext.longitude());
            row.setOpeningHours(ext.opensAt() != null && ext.closesAt() != null
                    ? "{\"open\":\"" + ext.opensAt() + "\",\"close\":\"" + ext.closesAt() + "\"}" : null);
            row.setEstimatedCost(ext.estimatedCost());
            row.setPriceSource(ext.priceSource());
            row.setPriceUpdatedAt(ext.estimatedCost() == null ? null : now);
            row.setProviderUrl(ext.providerUrl());
            row.setNotability(ext.notability());
            row.setUpdatedAt(now);
            toSave.add(row);
        }
        placeRepository.saveAll(toSave);
        return new ImportResult(inserted, updated, skipped);
    }
}