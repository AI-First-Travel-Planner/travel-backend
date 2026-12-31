package com.aitravelplanner.trip.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TripRepository extends JpaRepository<TripEntity, UUID> {

    /** Người gọi là Trưởng nhóm hoặc thành viên (TASK-213). */
    String CAN_VIEW = "(t.accountId = :accountId or exists (select 1 from TripMemberEntity m "
            + "where m.tripId = t.id and m.accountId = :accountId))";

    /** Lọc theo người gọi ngay trong truy vấn (R-03) — không đọc rồi so sau. */
    @Query("select t from TripEntity t where t.id = :id and " + CAN_VIEW)
    Optional<TripEntity> findViewable(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Như trên nhưng khoá dòng ({@code FOR UPDATE}) tới hết giao dịch hiện tại — tạo job từ đúng bản chuyến đi (BUG-005). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TripEntity t where t.id = :id and " + CAN_VIEW)
    Optional<TripEntity> lockViewable(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /**
     * Đổi Trưởng nhóm; tăng {@code version} để lần sửa chuyến đang mở ở máy người cũ nhận xung đột. Bỏ bản đã đọc trong
     * phiên, vì phiên kéo dài hết request.
     */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE trip SET account_id = :to, version = version + 1, updated_at = :now WHERE id = :id",
            nativeQuery = true)
    void changeOwner(@Param("id") UUID id, @Param("to") UUID to, @Param("now") java.time.Instant now);

    /** Khoá dòng, không kiểm người gọi: chỉ cho {@code TripService.lockForJoin}. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TripEntity t where t.id = :id")
    Optional<TripEntity> lockById(@Param("id") UUID id);

    /** Khoá chia sẻ ({@code FOR SHARE}): đọc lịch trình không xen giữa lúc chọn phương án đang thay (TASK-016). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    @Query("select t from TripEntity t where t.id = :id and " + CAN_VIEW)
    Optional<TripEntity> lockSharedViewable(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /**
     * Một trang chuyến đi của mình hoặc được mời, sửa gần nhất trước (CQ-TR-02); {@code id} giảm dần khi {@code updatedAt}
     * trùng để phân trang ổn định. Dùng {@code offset} thô của contract, không quy đổi sang số trang.
     */
    @Query("select t from TripEntity t where " + CAN_VIEW
            + " order by t.updatedAt desc, t.id desc limit :limit offset :offset")
    List<TripEntity> findViewablePage(@Param("accountId") UUID accountId, @Param("limit") int limit,
                                      @Param("offset") int offset);

    @Query("select count(t) from TripEntity t where " + CAN_VIEW)
    long countViewable(@Param("accountId") UUID accountId);

    /** Xoá theo {@code id} và {@code account_id} trong một câu (R-03); {@code trip_destination} xoá theo FK cascade. */
    @Modifying
    @Query("delete from TripEntity t where t.id = :id and t.accountId = :accountId")
    int deleteByIdAndAccountId(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Xoá cờ lệch khi chọn phương án (TASK-016) — câu lệnh thẳng, không qua {@code @Version}. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "UPDATE trip SET itinerary_mismatch = false, itinerary_mismatch_reasons = '{}' WHERE id = :id",
            nativeQuery = true)
    int clearItineraryMismatch(@Param("id") UUID id);

    /** Chuyến của mình hoặc được mời đang đi vào ngày {@code day}, mới tạo trước (TASK-187). */
    @Query("select t from TripEntity t where " + CAN_VIEW + " and t.startDate <= :day and t.endDate >= :day "
            + "order by t.id desc")
    List<TripEntity> findOngoing(@Param("accountId") UUID accountId, @Param("day") java.time.LocalDate day);

    /** Id chuyến có điểm đến {@code destinationId} ở bất kỳ vị trí nào ({@code trip_destination}). */
    @Query(value = "select trip_id from trip_destination where destination_id = :destinationId", nativeQuery = true)
    List<UUID> findIdsByDestinationId(@Param("destinationId") UUID destinationId);
}
