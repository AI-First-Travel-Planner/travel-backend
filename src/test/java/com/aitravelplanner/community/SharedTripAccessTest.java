package com.aitravelplanner.community;

import com.aitravelplanner.community.application.SharedTripAccess;
import com.aitravelplanner.community.domain.ShareLevel;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** TASK-054 TC-10 · {@code community-api.md} §2 "Quyền trên chuyến được chia sẻ". */
class SharedTripAccessTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID VIEWER = UUID.randomUUID();

    @Test
    void owner_alwaysSeesOwnTrip() {
        assertThat(SharedTripAccess.canView(OWNER, OWNER, ShareLevel.PRIVATE, null, null, false)).isTrue();
        assertThat(SharedTripAccess.canView(OWNER, OWNER, ShareLevel.LINK, "t1", null, false)).isTrue();
    }

    @Test
    void public_visibleToAnyone_unlessBlocked() {
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.PUBLIC, "t1", null, false)).isTrue();
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.PUBLIC, "t1", null, true)).isFalse();
    }

    @Test
    void link_needsGrantForCurrentToken() {
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.LINK, "t2", "t2", false)).isTrue();
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.LINK, "t2", "t1", false)).isFalse();
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.LINK, "t2", null, false)).isFalse();
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.LINK, "t2", "t2", true)).isFalse();
    }

    @Test
    void private_hiddenFromOthers() {
        assertThat(SharedTripAccess.canView(VIEWER, OWNER, ShareLevel.PRIVATE, null, "t1", false)).isFalse();
    }
}
