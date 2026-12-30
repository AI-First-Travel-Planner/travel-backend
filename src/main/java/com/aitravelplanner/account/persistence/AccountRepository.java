package com.aitravelplanner.account.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {

    Optional<AccountEntity> findByFirebaseUid(String firebaseUid);

    /** Cặp {@code [id, displayName]} cho các id có tài khoản (TASK-067, cộng đồng đọc tên theo lô). */
    @org.springframework.data.jpa.repository.Query("select a.id, a.displayName from AccountEntity a where a.id in :ids")
    java.util.List<Object[]> findDisplayNames(@org.springframework.data.repository.query.Param("ids") java.util.Collection<UUID> ids);

    /** Số điện thoại đã chuẩn hoá {@code +84…} (TASK-044). */
    Optional<AccountEntity> findByPhoneNumber(String phoneNumber);

    /** Email không phân biệt hoa thường, tạo sớm nhất trước (TASK-034 §6). */
    @org.springframework.data.jpa.repository.Query(
            "select a from AccountEntity a where lower(a.email) = lower(:email) order by a.createdAt asc")
    java.util.List<AccountEntity> findByEmailIgnoreCase(@org.springframework.data.repository.query.Param("email") String email);

    /** Có tài khoản khác dùng {@code email} làm email đăng nhập hoặc email liên hệ (TASK-045 FR-T045-2). */
    @org.springframework.data.jpa.repository.Query("select count(a) > 0 from AccountEntity a where a.id <> :id "
            + "and (lower(a.email) = lower(:email) or lower(a.contactEmail) = lower(:email))")
    boolean emailUsedByOther(@org.springframework.data.repository.query.Param("id") java.util.UUID id,
                             @org.springframework.data.repository.query.Param("email") String email);

    /** Khoá dòng tài khoản ({@code FOR UPDATE}) tới hết giao dịch — xoá tài khoản (TASK-017). */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select a from AccountEntity a where a.firebaseUid = :uid")
    Optional<AccountEntity> lockByFirebaseUid(@org.springframework.data.repository.query.Param("uid") String uid);

    /** Xoá thật; dữ liệu của tài khoản đi theo FK {@code ON DELETE CASCADE} (DB-09). */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query(value = "DELETE FROM account WHERE id = :id", nativeQuery = true)
    int deleteNow(@org.springframework.data.repository.query.Param("id") UUID id);

    /** Giữ các tài khoản này không bị xoá tới hết giao dịch; khoá theo thứ tự id. @return id còn tài khoản */
    @org.springframework.data.jpa.repository.Query(value = "SELECT id FROM account WHERE id IN (:ids) ORDER BY id FOR KEY SHARE", nativeQuery = true)
    java.util.List<java.util.UUID> holdExisting(@org.springframework.data.repository.query.Param("ids") java.util.Collection<java.util.UUID> ids);
}
