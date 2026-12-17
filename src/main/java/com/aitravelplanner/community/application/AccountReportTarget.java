package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.community.domain.ReportTargetType;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

/** Báo cáo {@code account}: tài khoản phải tồn tại và không chặn hai chiều với người báo. */
@Component
public class AccountReportTarget implements ReportTarget {

    private final AccountService accounts;
    private final CommunityAccess access;

    public AccountReportTarget(AccountService accounts, CommunityAccess access) {
        this.accounts = accounts;
        this.access = access;
    }

    @Override
    public ReportTargetType type() {
        return ReportTargetType.ACCOUNT;
    }

    @Override
    public Optional<UUID> ownerOf(UUID targetId, UUID viewer) {
        if (!accounts.exists(targetId) || access.isBlockedEitherWay(targetId, viewer)) {
            return Optional.empty();
        }
        return Optional.of(targetId);
    }
}
