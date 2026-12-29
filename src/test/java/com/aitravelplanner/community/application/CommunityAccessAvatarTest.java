package com.aitravelplanner.community.application;

import com.aitravelplanner.account.application.AccountService;
import com.aitravelplanner.community.domain.CommunityProfile;
import com.aitravelplanner.community.domain.ProfileVisibility;
import com.aitravelplanner.community.persistence.CommunityBlockRepository;
import com.aitravelplanner.community.persistence.CommunityFollowRepository;
import com.aitravelplanner.community.persistence.CommunityHideRepository;
import com.aitravelplanner.community.persistence.CommunityProfileRepository;
import com.aitravelplanner.community.persistence.HiddenPostRepository;
import com.aitravelplanner.media.application.MediaService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** TASK-177 TC-06 · FR-T177-3: số lần đọc ảnh, đọc danh sách chặn không tăng theo số người. */
@ExtendWith(MockitoExtension.class)
class CommunityAccessAvatarTest {

    private static final UUID VIEWER = UUID.randomUUID();

    @Mock
    CommunityProfileRepository profiles;
    @Mock
    CommunityFollowRepository follows;
    @Mock
    CommunityBlockRepository blocks;
    @Mock
    CommunityHideRepository hides;
    @Mock
    HiddenPostRepository hiddenPosts;
    @Mock
    AccountService accounts;
    @Mock
    MediaService media;

    @InjectMocks
    CommunityAccess access;

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    void avatarsReadOnce(int people) {
        List<CommunityProfile> rows = rows(people, true);
        when(profiles.findAll(any())).thenReturn(rows);
        access.summaries(rows.stream().map(CommunityProfile::accountId).toList(), VIEWER);
        verify(media, times(1)).refs(argThat(ids -> ids.size() == people));
        verify(blocks, times(1)).eitherWay(VIEWER);
    }

    @Test
    void nobodyHasAvatar_noExtraRead() {
        List<CommunityProfile> rows = rows(5, false);
        when(profiles.findAll(any())).thenReturn(rows);
        access.summaries(rows.stream().map(CommunityProfile::accountId).toList(), VIEWER);
        verify(media, never()).refs(any());
        verify(blocks, never()).eitherWay(any());
    }

    private static List<CommunityProfile> rows(int n, boolean withAvatar) {
        return IntStream.range(0, n).mapToObj(i -> new CommunityProfile(UUID.randomUUID(), null, null, null,
                ProfileVisibility.PRIVATE, withAvatar ? UUID.randomUUID() : null)).toList();
    }
}
