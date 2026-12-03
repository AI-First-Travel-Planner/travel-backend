package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.social.application.CommunityPostService;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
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

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bài viết cộng đồng sau khi bỏ {@code user_profile} (journal 2026-11-15-remove-user-profile):
 * tạo/đọc bài vẫn chạy, response giữ nguyên các trường, {@code authorName} có mặt và bằng {@code null}.
 */
class CommunityPostControllerTest {

    private static final UUID VIEWER_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID AUTHOR_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID POST_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 15, 9, 30);

    private CommunityPostService postService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        postService = mock(CommunityPostService.class);
        mvc = MockMvcBuilders.standaloneSetup(new CommunityPostController(postService))
                .setCustomArgumentResolvers(new FixedAccountResolver(new AccountRef(VIEWER_ID)))
                .build();
    }

    @Test
    void createPost_returns201_withAllFields_andNullAuthorName() throws Exception {
        CommunityPostEntity saved = postEntity(VIEWER_ID);
        when(postService.create(eq(VIEWER_ID), eq("Đà Lạt 3 ngày"), eq("Lịch trình thong thả"),
                eq(List.of("https://img.example/1.jpg")), eq(true), isNull())).thenReturn(saved);
        when(postService.statsOf(POST_ID, VIEWER_ID)).thenReturn(new CommunityPostService.PostStats(0, 0, false));
        when(postService.mediaUrlsOf(saved)).thenReturn(List.of("https://img.example/1.jpg"));

        mvc.perform(post("/api/app/v1/community/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Đà Lạt 3 ngày","content":"Lịch trình thong thả",
                                 "mediaUrls":["https://img.example/1.jpg"],"isPublic":true}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.data.title").value("Đà Lạt 3 ngày"))
                .andExpect(jsonPath("$.data.content").value("Lịch trình thong thả"))
                .andExpect(jsonPath("$.data.mediaUrls[0]").value("https://img.example/1.jpg"))
                .andExpect(jsonPath("$.data.isPublic").value(true))
                .andExpect(jsonPath("$.data.likeCount").value(0))
                .andExpect(jsonPath("$.data.commentCount").value(0))
                .andExpect(jsonPath("$.data.liked").value(false))
                .andExpect(jsonPath("$.data", hasKey("authorName")))
                .andExpect(jsonPath("$.data.authorName").value(nullValue()));
    }

    @Test
    void createPost_blankTitle_isRejected_andNothingIsSaved() throws Exception {
        mvc.perform(post("/api/app/v1/community/posts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\" \",\"content\":\"x\"}"))
                .andExpect(status().isBadRequest());

        verify(postService, never()).create(any(), any(), any(), any(), any(), any());
    }

    @Test
    void listPosts_returnsPublicPosts_withStats_andNullAuthorName() throws Exception {
        CommunityPostEntity other = postEntity(AUTHOR_ID);
        when(postService.listPublic(0, 10)).thenReturn(new PageImpl<>(List.of(other), PageRequest.of(0, 10), 1));
        when(postService.statsOf(POST_ID, VIEWER_ID)).thenReturn(new CommunityPostService.PostStats(3, 2, true));
        when(postService.mediaUrlsOf(other)).thenReturn(List.of());

        mvc.perform(get("/api/app/v1/community/posts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.data[0].likeCount").value(3))
                .andExpect(jsonPath("$.data[0].commentCount").value(2))
                .andExpect(jsonPath("$.data[0].liked").value(true))
                .andExpect(jsonPath("$.data[0]", hasKey("authorName")))
                .andExpect(jsonPath("$.data[0].authorName").value(nullValue()))
                .andExpect(jsonPath("$.pagination.limit").value(10))
                .andExpect(jsonPath("$.pagination.offset").value(0))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    @Test
    void browseItineraries_usesSamePublicListing() throws Exception {
        when(postService.listPublic(anyInt(), anyInt())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/api/app/v1/community/itineraries").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.pagination.offset").value(5));

        verify(postService).listPublic(1, 5);
    }

    private static CommunityPostEntity postEntity(UUID authorId) {
        return CommunityPostEntity.builder()
                .id(POST_ID)
                .accountId(authorId)
                .title("Đà Lạt 3 ngày")
                .content("Lịch trình thong thả")
                .mediaUrls("[\"https://img.example/1.jpg\"]")
                .isPublic(true)
                .createdAt(CREATED_AT)
                .updatedAt(CREATED_AT)
                .build();
    }
}
