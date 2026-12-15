package com.aitravelplanner.social.api.controller;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.GlobalExceptionHandler;
import com.aitravelplanner.social.application.CommunityPostService;
import com.aitravelplanner.social.application.PostInteractionService;
import com.aitravelplanner.social.application.SocialProfileService;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.PostCommentEntity;
import com.aitravelplanner.social.persistence.SavedItineraryEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Controller tests cho bài viết cộng đồng, bình luận, lượt thích và lưu lịch trình.
 * Bảo toàn kiểm chứng từ journal 2026-11-15-remove-user-profile và bao phủ đầy đủ các endpoint bổ sung.
 */
class CommunityPostControllerTest {

    private static final UUID VIEWER_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID AUTHOR_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID POST_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");
    private static final UUID COMMENT_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");
    private static final UUID ITINERARY_ID = UUID.fromString("0192f000-0000-7000-8000-0000000000e5");
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 11, 15, 9, 30);

    private CommunityPostService postService;
    private PostInteractionService interactionService;
    private SocialProfileService profileService;
    private MockMvc mvc;
    private MockMvc mvcWithAdvice;

    @BeforeEach
    void setUp() {
        postService = mock(CommunityPostService.class);
        interactionService = mock(PostInteractionService.class);
        profileService = mock(SocialProfileService.class);
        CommunityPostController controller = new CommunityPostController(postService, interactionService, profileService);
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new FixedAccountResolver(new AccountRef(VIEWER_ID)))
                .build();
        mvcWithAdvice = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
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
        when(postService.statsOf(eq(List.of(POST_ID)), eq(VIEWER_ID)))
                .thenReturn(Map.of(POST_ID, new CommunityPostService.PostStats(3, 2, true)));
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
    void browseItineraries_usesItineraryOnlyListing_notPublicFeed() throws Exception {
        when(postService.listSharedItineraries(anyInt(), anyInt())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/api/app/v1/community/itineraries").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.pagination.offset").value(5));

        verify(postService).listSharedItineraries(1, 5);
        verify(postService, never()).listPublic(anyInt(), anyInt());
    }

    @Test
    void getMyPosts_returnsAuthorPosts_withPagination() throws Exception {
        CommunityPostEntity mine = postEntity(VIEWER_ID);
        mine.setPublic(false);
        when(postService.listByAuthor(VIEWER_ID, 0, 10))
                .thenReturn(new PageImpl<>(List.of(mine), PageRequest.of(0, 10), 1));
        when(postService.statsOf(eq(List.of(POST_ID)), eq(VIEWER_ID)))
                .thenReturn(Map.of(POST_ID, new CommunityPostService.PostStats(0, 0, false)));
        when(profileService.displayNamesOf(any())).thenReturn(Map.of(VIEWER_ID, "Minh"));
        when(postService.mediaUrlsOf(mine)).thenReturn(List.of());

        mvcWithAdvice.perform(get("/api/app/v1/community/posts/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.data[0].isPublic").value(false))
                .andExpect(jsonPath("$.data[0].authorName").value("Minh"))
                .andExpect(jsonPath("$.pagination.total").value(1));
    }

    @Test
    void getPost_returnsDetail_andHidesPrivatePostWith404() throws Exception {
        CommunityPostEntity p = postEntity(AUTHOR_ID);
        when(postService.get(POST_ID, VIEWER_ID)).thenReturn(p);
        when(postService.statsOf(POST_ID, VIEWER_ID)).thenReturn(new CommunityPostService.PostStats(1, 2, true));
        when(profileService.displayNameOf(AUTHOR_ID)).thenReturn("Tác giả");
        when(postService.mediaUrlsOf(p)).thenReturn(List.of());

        mvcWithAdvice.perform(get("/api/app/v1/community/posts/{postId}", POST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(POST_ID.toString()))
                .andExpect(jsonPath("$.data.authorName").value("Tác giả"));

        when(postService.get(POST_ID, VIEWER_ID)).thenThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND));
        mvcWithAdvice.perform(get("/api/app/v1/community/posts/{postId}", POST_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    }

    @Test
    void updatePost_returnsUpdated_andRejectsUnauthorizedWith403() throws Exception {
        CommunityPostEntity updated = postEntity(VIEWER_ID);
        updated.setTitle("Tiêu đề mới");
        updated.setPublic(false);
        when(postService.update(eq(POST_ID), eq(VIEWER_ID), eq("Tiêu đề mới"), eq("Nội dung mới"),
                eq(List.of()), eq(false))).thenReturn(updated);
        when(postService.statsOf(POST_ID, VIEWER_ID)).thenReturn(new CommunityPostService.PostStats(0, 0, false));
        when(postService.mediaUrlsOf(updated)).thenReturn(List.of());

        mvcWithAdvice.perform(put("/api/app/v1/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Tiêu đề mới\",\"content\":\"Nội dung mới\",\"mediaUrls\":[],\"isPublic\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("Tiêu đề mới"))
                .andExpect(jsonPath("$.data.isPublic").value(false));

        doThrow(new ApiException(ErrorCode.UNAUTHORIZED)).when(postService)
                .update(any(), any(), any(), any(), any(), any());
        mvcWithAdvice.perform(put("/api/app/v1/community/posts/{postId}", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"x\",\"content\":\"y\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void deletePost_succeeds_andMapsUnauthorizedTo403() throws Exception {
        mvcWithAdvice.perform(delete("/api/app/v1/community/posts/{postId}", POST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(postService).delete(POST_ID, VIEWER_ID);

        doThrow(new ApiException(ErrorCode.UNAUTHORIZED)).when(postService).delete(POST_ID, VIEWER_ID);
        mvcWithAdvice.perform(delete("/api/app/v1/community/posts/{postId}", POST_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void likeAndUnlike_delegateViewerAccount_andMap404OnHiddenPost() throws Exception {
        when(interactionService.like(POST_ID, VIEWER_ID))
                .thenReturn(new PostInteractionService.LikeState(POST_ID, 1, true));
        when(interactionService.unlike(POST_ID, VIEWER_ID))
                .thenReturn(new PostInteractionService.LikeState(POST_ID, 0, false));

        mvcWithAdvice.perform(post("/api/app/v1/community/posts/{postId}/like", POST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liked").value(true))
                .andExpect(jsonPath("$.data.likeCount").value(1));

        mvcWithAdvice.perform(delete("/api/app/v1/community/posts/{postId}/like", POST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liked").value(false));

        when(interactionService.like(POST_ID, VIEWER_ID)).thenThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND));
        mvcWithAdvice.perform(post("/api/app/v1/community/posts/{postId}/like", POST_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMMON_NOT_FOUND"));
    }

    @Test
    void comments_listAddEditDelete_workAndEnforceValidation() throws Exception {
        PostCommentEntity c = PostCommentEntity.builder()
                .id(COMMENT_ID).postId(POST_ID).accountId(VIEWER_ID).content("Hay quá")
                .createdAt(CREATED_AT).updatedAt(CREATED_AT).build();
        when(interactionService.listComments(POST_ID, VIEWER_ID, 0, 20))
                .thenReturn(new PageImpl<>(List.of(c), PageRequest.of(0, 20), 1));
        when(profileService.displayNamesOf(any())).thenReturn(Map.of(VIEWER_ID, "An"));
        when(profileService.displayNameOf(VIEWER_ID)).thenReturn("An");
        when(interactionService.addComment(POST_ID, VIEWER_ID, null, "Hay quá")).thenReturn(c);
        when(interactionService.editComment(POST_ID, COMMENT_ID, VIEWER_ID, "Đã sửa")).thenReturn(c);

        mvcWithAdvice.perform(get("/api/app/v1/community/posts/{postId}/comments", POST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(COMMENT_ID.toString()))
                .andExpect(jsonPath("$.data[0].authorName").value("An"))
                .andExpect(jsonPath("$.pagination.total").value(1));

        mvcWithAdvice.perform(post("/api/app/v1/community/posts/{postId}/comments", POST_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Hay quá\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").value(COMMENT_ID.toString()));

        mvcWithAdvice.perform(put("/api/app/v1/community/posts/{postId}/comments/{commentId}", POST_ID, COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"Đã sửa\"}"))
                .andExpect(status().isOk());

        mvcWithAdvice.perform(put("/api/app/v1/community/posts/{postId}/comments/{commentId}", POST_ID, COMMENT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\" \"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("COMMON_VALIDATION_FAILED"));

        mvcWithAdvice.perform(delete("/api/app/v1/community/posts/{postId}/comments/{commentId}", POST_ID, COMMENT_ID))
                .andExpect(status().isOk());
        verify(interactionService).deleteComment(POST_ID, COMMENT_ID, VIEWER_ID);
    }

    @Test
    void saveUnsaveAndListSaved_delegateToService_andRejectInvalidUuid() throws Exception {
        when(interactionService.saveItinerary(ITINERARY_ID, VIEWER_ID))
                .thenReturn(new PostInteractionService.SaveState(ITINERARY_ID, true));
        when(interactionService.unsaveItinerary(ITINERARY_ID, VIEWER_ID))
                .thenReturn(new PostInteractionService.SaveState(ITINERARY_ID, false));
        SavedItineraryEntity saved = SavedItineraryEntity.builder()
                .id(UUID.randomUUID()).accountId(VIEWER_ID).itineraryId(ITINERARY_ID).savedAt(CREATED_AT).build();
        when(interactionService.listSavedItineraries(VIEWER_ID, 0, 20))
                .thenReturn(new PageImpl<>(List.of(saved), PageRequest.of(0, 20), 1));

        mvcWithAdvice.perform(post("/api/app/v1/community/itineraries/{id}/save", ITINERARY_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.saved").value(true));

        mvcWithAdvice.perform(delete("/api/app/v1/community/itineraries/{id}/save", ITINERARY_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.saved").value(false));

        mvcWithAdvice.perform(get("/api/app/v1/community/itineraries/saved"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].itineraryId").value(ITINERARY_ID.toString()))
                .andExpect(jsonPath("$.pagination.total").value(1));

        mvcWithAdvice.perform(get("/api/app/v1/community/posts/{postId}", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("COMMON_BAD_REQUEST"));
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
