package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.SocialFollowEntity;
import com.aitravelplanner.social.persistence.SocialFollowRepository;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import com.aitravelplanner.social.persistence.SocialProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Theo dõi: chống tự theo dõi, đích không tồn tại, idempotent, danh sách phân trang. */
class SocialFollowServiceTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID TARGET = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID THIRD = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");

    private SocialFollowRepository follows;
    private SocialProfileRepository profiles;
    private SocialFollowService service;

    @BeforeEach
    void setUp() {
        follows = mock(SocialFollowRepository.class);
        profiles = mock(SocialProfileRepository.class);
        service = new SocialFollowService(follows, profiles);
    }

    private static void assertCode(Throwable t, ErrorCode code) {
        assertThat(t).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void follow_self_isRejected_andNothingWritten() {
        assertThatThrownBy(() -> service.follow(ME, ME)).satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(follows, never()).insertIfAbsent(any(), any(), any(), any());
    }

    @Test
    void follow_unknownAccount_isNotFound_not500() {
        when(follows.accountExists(TARGET)).thenReturn(false);

        assertThatThrownBy(() -> service.follow(ME, TARGET)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(follows, never()).insertIfAbsent(any(), any(), any(), any());
    }

    @Test
    void follow_isIdempotent_andReportsStats() {
        when(follows.accountExists(TARGET)).thenReturn(true);
        when(follows.countByFollowingId(TARGET)).thenReturn(1L);
        when(follows.existsByFollowerIdAndFollowingId(ME, TARGET)).thenReturn(true);

        SocialFollowService.FollowStats first = service.follow(ME, TARGET);
        SocialFollowService.FollowStats second = service.follow(ME, TARGET);

        assertThat(first).isEqualTo(second).isEqualTo(new SocialFollowService.FollowStats(1, 0, true));
        verify(follows, org.mockito.Mockito.times(2)).insertIfAbsent(any(), org.mockito.ArgumentMatchers.eq(ME),
                org.mockito.ArgumentMatchers.eq(TARGET), any());
    }

    @Test
    void unfollow_isIdempotent() {
        assertThat(service.unfollow(ME, TARGET)).isEqualTo(new SocialFollowService.FollowStats(0, 0, false));
        assertThat(service.unfollow(ME, TARGET)).isEqualTo(new SocialFollowService.FollowStats(0, 0, false));

        verify(follows, org.mockito.Mockito.times(2)).deleteRelation(ME, TARGET);
    }

    @Test
    void followers_unknownAccount_isNotFound() {
        when(follows.accountExists(TARGET)).thenReturn(false);

        assertThatThrownBy(() -> service.followersOf(TARGET, 0, 20)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));
        assertThatThrownBy(() -> service.followingOf(TARGET, 0, 20)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void followers_returnsFollowerProfiles_withOneProfileLookupForTheWholePage() {
        when(follows.accountExists(TARGET)).thenReturn(true);
        LocalDateTime t = LocalDateTime.of(2026, 12, 15, 10, 0);
        SocialFollowEntity f1 = SocialFollowEntity.builder().id(UUID.randomUUID()).followerId(ME).followingId(TARGET)
                .createdAt(t).build();
        SocialFollowEntity f2 = SocialFollowEntity.builder().id(UUID.randomUUID()).followerId(THIRD).followingId(TARGET)
                .createdAt(t.minusHours(1)).build();
        when(follows.findFollowers(TARGET, PageRequest.of(1, 2)))
                .thenReturn(new PageImpl<>(List.of(f1, f2), PageRequest.of(1, 2), 5));
        when(profiles.findByAccountIdIn(any())).thenReturn(List.of(SocialProfileEntity.builder().accountId(ME)
                .displayName("Tôi").avatarUrl("https://a/1.png").build()));

        Page<SocialFollowService.FollowEntry> page = service.followersOf(TARGET, 1, 2);

        assertThat(page.getTotalElements()).isEqualTo(5);
        assertThat(page.getContent()).containsExactly(
                new SocialFollowService.FollowEntry(ME, "Tôi", "https://a/1.png", t),
                new SocialFollowService.FollowEntry(THIRD, null, null, t.minusHours(1)));
        verify(profiles, org.mockito.Mockito.times(1)).findByAccountIdIn(any());
    }

    @Test
    void following_listsTheFollowedSide() {
        when(follows.accountExists(ME)).thenReturn(true);
        SocialFollowEntity f = SocialFollowEntity.builder().id(UUID.randomUUID()).followerId(ME).followingId(TARGET)
                .createdAt(LocalDateTime.of(2026, 12, 15, 9, 0)).build();
        when(follows.findFollowing(ME, PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of(f)));
        when(profiles.findByAccountIdIn(any())).thenReturn(List.of());

        Page<SocialFollowService.FollowEntry> page = service.followingOf(ME, 0, 20);

        assertThat(page.getContent()).extracting(SocialFollowService.FollowEntry::accountId).containsExactly(TARGET);
    }

    @Test
    void emptyPage_doesNotQueryProfiles() {
        when(follows.accountExists(TARGET)).thenReturn(true);
        when(follows.findFollowers(any(), any())).thenReturn(new PageImpl<>(List.of()));

        assertThat(service.followersOf(TARGET, 0, 20).getContent()).isEmpty();

        verify(profiles, never()).findByAccountIdIn(any());
    }
}
