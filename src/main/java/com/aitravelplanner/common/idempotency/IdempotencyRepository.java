package com.aitravelplanner.common.idempotency;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, UUID> {

    Optional<IdempotencyRecord> findByScopeAndMethodAndPathAndIdemKey(String scope, String method, String path,
                                                                      String idemKey);

    @Modifying
    @Query("delete from IdempotencyRecord r where r.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);

    /**
     * Khoá bản ghi {@code in_progress} mà request này đang giữ ({@code FOR UPDATE}) trong giao dịch ghi tài nguyên
     * (BUG-003). Rỗng ⇒ đã bị request khác giành quyền.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from IdempotencyRecord r where r.id = :id and r.ownerToken = :token and r.state = 'in_progress'")
    Optional<IdempotencyRecord> lockOwned(@Param("id") UUID id, @Param("token") UUID token);

    /**
     * Giành quyền bản ghi {@code in_progress} đã hết giữ chỗ. Chờ khoá dòng nếu request cũ còn trong giao dịch;
     * request cũ commit ⇒ bản ghi thành {@code completed} ⇒ không đổi dòng nào.
     */
    @Modifying
    @Query("update IdempotencyRecord r set r.ownerToken = :token, r.leaseUntil = :lease where r.id = :id "
            + "and r.state = 'in_progress' and r.leaseUntil is not null and r.leaseUntil <= :now")
    int takeOver(@Param("id") UUID id, @Param("token") UUID token, @Param("lease") Instant lease,
                 @Param("now") Instant now);

    @Modifying
    @Query("update IdempotencyRecord r set r.state = 'completed', r.responseStatus = :status, r.responseBody = :body "
            + "where r.id = :id and r.state = 'in_progress'")
    int completeIfInProgress(@Param("id") UUID id, @Param("status") int status, @Param("body") String body);

    @Modifying
    @Query("delete from IdempotencyRecord r where r.id = :id and r.state = 'in_progress'")
    int deleteIfInProgress(@Param("id") UUID id);
}
