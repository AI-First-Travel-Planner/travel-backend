package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {

    Optional<AccountEntity> findByFirebaseUid(String firebaseUid);

    /** Khoá dòng tài khoản ({@code FOR UPDATE}) tới hết giao dịch — xoá tài khoản (TASK-017). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select a from AccountEntity a where a.firebaseUid = :uid")
    Optional<AccountEntity> lockByFirebaseUid(@org.springframework.data.repository.query.Param("uid") String uid);

    /** Xoá thật; dữ liệu của tài khoản đi theo FK {@code ON DELETE CASCADE} (DB-09). */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query(value = "DELETE FROM account WHERE id = :id", nativeQuery = true)
    int deleteNow(@org.springframework.data.repository.query.Param("id") UUID id);
}
