package com.aitravelplanner.social.persistence;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ReviewRepository extends JpaRepository<ReviewEntity, UUID> {

    /** Đánh giá của một địa điểm, mới nhất trước; cùng thời điểm thì id lớn trước. */
    @Query("select r from ReviewEntity r where r.placeId = :placeId order by r.createdAt desc, r.id desc")
    Page<ReviewEntity> findByPlace(@Param("placeId") UUID placeId, Pageable pageable);

    /** Một người một đánh giá cho mỗi địa điểm. */
    Optional<ReviewEntity> findByAccountIdAndPlaceId(UUID accountId, UUID placeId);

    /** Điểm trung bình của một địa điểm — tính từ bảng {@code review}, không lưu cột tổng hợp. */
    @Query("SELECT AVG(r.rating) FROM ReviewEntity r WHERE r.placeId = :placeId")
    Double getAverageRating(@Param("placeId") UUID placeId);
}
