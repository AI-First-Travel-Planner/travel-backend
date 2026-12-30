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

    /** Xoá mọi khoá của một phạm vi (xoá tài khoản — body lưu có dữ liệu cá nhân, TASK-017). */
    @Modifying
    @Query("delete from IdempotencyRecord r where r.scope = :scope")
    int deleteByScope(@Param("scope") String scope);

    /**
     * Xoá khoá của một phạm vi có {@code pathPart} (chữ thường) trong đường dẫn. Dòng đang bị giao dịch khác khoá thì bỏ
     * qua, không chờ (TASK-171 §6.3).
     */
    @Modifying
    @Query(value = "DELETE FROM idempotency_key WHERE id IN (SELECT k.id FROM idempotency_key k WHERE k.scope = :scope "
            + "AND position(:pathPart IN lower(k.path)) > 0 FOR UPDATE SKIP LOCKED)", nativeQuery = true)
    int deleteUnlockedByScopeAndPathPart(@Param("scope") String scope, @Param("pathPart") String pathPart);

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

    /**
     * Chốt bản ghi còn {@code in_progress} mà request này còn giữ ({@code owner_token} khớp). Request đã mất quyền
     * (bị giành sau khi hết giữ chỗ) ⇒ không đổi dòng nào.
     */
    @Modifying
    @Query("update IdempotencyRecord r set r.state = 'completed', r.responseStatus = :status, r.responseBody = :body "
            + "where r.id = :id and r.ownerToken = :token and r.state = 'in_progress'")
    int completeIfOwned(@Param("id") UUID id, @Param("token") UUID token, @Param("status") int status,
                        @Param("body") String body);

    /** Xoá bản ghi còn {@code in_progress} mà request này còn giữ; đã mất quyền ⇒ không xoá. */
    @Modifying
    @Query("delete from IdempotencyRecord r where r.id = :id and r.ownerToken = :token and r.state = 'in_progress'")
    int deleteIfOwned(@Param("id") UUID id, @Param("token") UUID token);
}
