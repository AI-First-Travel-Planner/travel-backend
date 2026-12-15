package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.GlobalExceptionHandler;
import com.aitravelplanner.social.application.SocialFollowService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.SocialProfileEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Controller tests cho hồ sơ công khai, theo dõi và danh sách followers/following. */
class SocialProfileControllerTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final LocalDateTime UPDATED = LocalDateTime.of(2026, 12, 15, 10, 0);

    private SocialProfileService profileService;
    private SocialFollowService followService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        profileService = mock(SocialProfileService.class);
        followService = mock(SocialFollowService.class);
        mvc = MockMvcBuilders.standaloneSetup(new SocialProfileController(profileService, followService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setCustomArgumentResolvers(new FixedAccountResolver(new AccountRef(ME)))
                .build();
    }

    @Test
    void profileMe_getPutAndValidation() throws Exception {
        SocialProfileEntity entity = SocialProfileEntity.builder()
                .accountId(ME).displayName("Linh").avatarUrl("https://a/1.png").bio("Đi khắp nơi").updatedAt(UPDATED)
                .build();
        when(profileService.requireByAccountId(ME)).thenReturn(entity);
        when(followService.statsOf(ME, ME)).thenReturn(new SocialFollowService.FollowStats(2, 3, false));
        when(profileService.upsert(ME, "Linh", "https://a/1.png", "Đi khắp nơi")).thenReturn(entity);

        mvc.perform(get("/api/app/v1/community/profile/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountId").value(ME.toString()))
                .andExpect(jsonPath("$.data.displayName").value("Linh"))
                .andExpect(jsonPath("$.data.followerCount").value(2))
                .andExpect(jsonPath("$.data.followingCount").value(3));

        mvc.perform(put("/api/app/v1/community/profile/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Linh\",\"avatarUrl\":\"https://a/1.png\",\"bio\":\"Đi khắp nơi\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Linh"));

        mvc.perform(put("/api/app/v1/community/profile/me")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\" \"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));
        verify(profileService, times(1)).upsert(any(), any(), any(), any());
    }

    @Test
    void followUnfollowAndLists_returnStatsAndPagedEntries() throws Exception {
        when(followService.follow(ME, OTHER)).thenReturn(new SocialFollowService.FollowStats(1, 0, true));
        when(followService.unfollow(ME, OTHER)).thenReturn(new SocialFollowService.FollowStats(0, 0, false));
        SocialFollowService.FollowEntry entry = new SocialFollowService.FollowEntry(
                ME, "Linh", "https://a/1.png", UPDATED);
        when(followService.followersOf(OTHER, 0, 20))
                .thenReturn(new PageImpl<>(List.of(entry), PageRequest.of(0, 20), 1));
        when(followService.followingOf(ME, 1, 5))
                .thenReturn(new PageImpl<>(List.of(new SocialFollowService.FollowEntry(OTHER, "An", null, UPDATED)),
                        PageRequest.of(1, 5), 6));

        mvc.perform(post("/api/app/v1/community/profiles/{accountId}/follow", OTHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.following").value(true))
                .andExpect(jsonPath("$.data.followerCount").value(1));

        mvc.perform(delete("/api/app/v1/community/profiles/{accountId}/follow", OTHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.following").value(false));

        mvc.perform(get("/api/app/v1/community/profiles/{accountId}/followers", OTHER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accountId").value(ME.toString()))
                .andExpect(jsonPath("$.data[0].displayName").value("Linh"))
                .andExpect(jsonPath("$.pagination.total").value(1));

        mvc.perform(get("/api/app/v1/community/profiles/{accountId}/following", ME)
                        .param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].accountId").value(OTHER.toString()))
                .andExpect(jsonPath("$.pagination.offset").value(5))
                .andExpect(jsonPath("$.pagination.total").value(6));

        when(profileService.requireByAccountId(OTHER)).thenThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND));
        mvc.perform(get("/api/app/v1/community/profiles/{accountId}", OTHER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    }
}
