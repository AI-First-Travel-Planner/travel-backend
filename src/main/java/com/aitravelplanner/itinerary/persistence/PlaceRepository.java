package com.aitravelplanner.itinerary.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PlaceRepository extends JpaRepository<PlaceEntity, UUID> {

    /**
     * Find place by Google Place ID
     */
    Optional<PlaceEntity> findByGooglePlaceId(String googlePlaceId);

    /**
     * Find places in a destination with status filter, ordered by name ascending
     */
    Page<PlaceEntity> findByDestinationIdAndStatusOrderByNameAsc(UUID destinationId, String status, Pageable pageable);

    /**
     * Find places by type with pagination, ordered by rating descending
     */
    Page<PlaceEntity> findByTypeOrderByRatingDesc(String type, Pageable pageable);

    /**
     * Địa điểm đang hoạt động của nhiều điểm đến — nguồn duy nhất cấp cho AI lập lịch
     */
    List<PlaceEntity> findByDestinationIdInAndStatusOrderByNameAsc(Collection<UUID> destinationIds, String status);

    Page<PlaceEntity> findByDestinationIdAndTypeInAndStatusOrderByRatingDesc(UUID destinationId, Collection<String> types,
                                                                           String status, Pageable pageable);

    /** Điểm đến còn place ACTIVE của một nguồn (vd {@code mock}). */
    @Query("SELECT DISTINCT p.destinationId FROM PlaceEntity p WHERE p.dataSource = :dataSource AND p.status = 'ACTIVE'")
    List<UUID> findDestinationIdsWithActiveSource(@Param("dataSource") String dataSource);

    /** Điểm đến có place ACTIVE của một nguồn mà chưa có độ nổi bật (nạp trước khi có cột {@code notability}). */
    @Query("SELECT DISTINCT p.destinationId FROM PlaceEntity p WHERE p.dataSource = :dataSource "
            + "AND p.status = 'ACTIVE' AND p.notability IS NULL")
    List<UUID> findDestinationIdsWithUnscoredSource(@Param("dataSource") String dataSource);

    /** Tắt (không xoá) place ACTIVE của một nguồn trong một điểm đến. */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PlaceEntity p SET p.status = 'INACTIVE', p.updatedAt = :now "
            + "WHERE p.destinationId = :destinationId AND p.dataSource = :dataSource AND p.status = 'ACTIVE'")
    int deactivateBySource(@Param("destinationId") UUID destinationId, @Param("dataSource") String dataSource,
                           @Param("now") java.time.LocalDateTime now);

    /** Mọi địa điểm của một điểm đến (mọi trạng thái) — dùng khi nạp từ nguồn ngoài để không tạo trùng. */
    List<PlaceEntity> findByDestinationId(UUID destinationId);

    /** Số địa điểm ACTIVE theo điểm đến + loại + nhóm. */
    interface TagCountRow {
        UUID getDestinationId();

        String getType();

        String getCategory();

        Long getPlaceCount();
    }

    @Query("""
            SELECT p.destinationId AS destinationId, p.type AS type, p.category AS category, COUNT(p) AS placeCount
            FROM PlaceEntity p
            WHERE p.status = 'ACTIVE' AND p.destinationId IN :destinationIds AND p.type IN :types
            GROUP BY p.destinationId, p.type, p.category
            """)
    List<TagCountRow> countActiveByTag(@Param("destinationIds") Collection<UUID> destinationIds,
                                       @Param("types") Collection<String> types);

    /** Một dòng kết quả tìm gần: id địa điểm + khoảng cách mặt cầu (mét) tính bằng PostGIS. */
    interface NearbyRow {
        UUID getId();

        Double getDistanceMeters();
    }

    String NEARBY_SELECT = """
            SELECT p.id AS id,
                   ST_Distance(
                       CAST(ST_SetSRID(ST_MakePoint(CAST(p.longitude AS double precision),
                                                    CAST(p.latitude AS double precision)), 4326) AS geography),
                       CAST(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326) AS geography)) AS distanceMeters
            FROM place p
            WHERE p.status = 'ACTIVE'
              AND ST_DWithin(
                       CAST(ST_SetSRID(ST_MakePoint(CAST(p.longitude AS double precision),
                                                    CAST(p.latitude AS double precision)), 4326) AS geography),
                       CAST(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326) AS geography),
                       :radius)
            """;

    /** Địa điểm ACTIVE trong bán kính {@code radius} mét, gần trước (API-33, API-34). */
    @Query(value = NEARBY_SELECT + " ORDER BY distanceMeters, p.id LIMIT :limit", nativeQuery = true)
    List<NearbyRow> findNearby(@Param("lat") double lat, @Param("lng") double lng, @Param("radius") double radius,
                               @Param("limit") int limit);

    /** Như {@link #findNearby} nhưng chỉ trong các điểm đến cho trước (API-34 có {@code tripId}). */
    @Query(value = NEARBY_SELECT + " AND p.destination_id IN (:destinationIds) ORDER BY distanceMeters, p.id LIMIT :limit",
            nativeQuery = true)
    List<NearbyRow> findNearbyInDestinations(@Param("lat") double lat, @Param("lng") double lng,
                                             @Param("radius") double radius, @Param("limit") int limit,
                                             @Param("destinationIds") Collection<UUID> destinationIds);
}
