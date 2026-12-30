package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripRepository extends JpaRepository<TripEntity, UUID> {

    /** Lọc theo tài khoản ngay trong truy vấn (R-03) — không đọc rồi so sau. */
    Optional<TripEntity> findByIdAndAccountId(UUID id, UUID accountId);

    /** Như trên nhưng khoá dòng ({@code FOR UPDATE}) tới hết giao dịch hiện tại — tạo job từ đúng bản chuyến đi (BUG-005). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TripEntity t where t.id = :id and t.accountId = :accountId")
    Optional<TripEntity> lockByIdAndAccountId(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Khoá chia sẻ ({@code FOR SHARE}): đọc lịch trình không xen giữa lúc chọn phương án đang thay (TASK-016). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    @Query("select t from TripEntity t where t.id = :id and t.accountId = :accountId")
    Optional<TripEntity> lockSharedByIdAndAccountId(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /**
     * Một trang chuyến đi của tài khoản, sửa gần nhất trước (CQ-TR-02); {@code id} giảm dần khi {@code updatedAt}
     * trùng để phân trang ổn định. Dùng {@code offset} thô của contract, không quy đổi sang số trang.
     */
    @Query("select t from TripEntity t where t.accountId = :accountId "
            + "order by t.updatedAt desc, t.id desc limit :limit offset :offset")
    List<TripEntity> findPageByAccountId(@Param("accountId") UUID accountId, @Param("limit") int limit,
                                         @Param("offset") int offset);

    long countByAccountId(UUID accountId);

    /** Xoá theo {@code id} và {@code account_id} trong một câu (R-03); {@code trip_destination} xoá theo FK cascade. */
    @Modifying
    @Query("delete from TripEntity t where t.id = :id and t.accountId = :accountId")
    int deleteByIdAndAccountId(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Xoá cờ lệch khi chọn phương án (TASK-016) — câu lệnh thẳng, không qua {@code @Version}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE trip SET itinerary_mismatch = false, itinerary_mismatch_reasons = '{}' WHERE id = :id",
            nativeQuery = true)
    int clearItineraryMismatch(@Param("id") UUID id);

    /** Chuyến của tài khoản đang đi vào ngày {@code day}, mới tạo trước (TASK-187). */
    @Query("select t from TripEntity t where t.accountId = :accountId and t.startDate <= :day and t.endDate >= :day "
            + "order by t.id desc")
    List<TripEntity> findOngoing(@Param("accountId") UUID accountId, @Param("day") java.time.LocalDate day);

    /** Id chuyến có điểm đến {@code destinationId} ở bất kỳ vị trí nào ({@code trip_destination}). */
    @Query(value = "select trip_id from trip_destination where destination_id = :destinationId", nativeQuery = true)
    List<UUID> findIdsByDestinationId(@Param("destinationId") UUID destinationId);
}
