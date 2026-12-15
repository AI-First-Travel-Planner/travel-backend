package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.CommunityPostEntity;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.social.persistence.PostCommentRepository;
import com.aitravelplanner.social.persistence.PostLikeRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Bài viết cộng đồng: browse lịch trình (BUG-SOCIAL-001), chia sẻ lịch trình, sửa/xoá có kiểm quyền, thống kê theo lô. */
class CommunityPostServiceTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID POST = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");
    private static final UUID POST_2 = UUID.fromString("0192f000-0000-7000-8000-0000000000c4");
    private static final UUID ITINERARY = UUID.fromString("0192f000-0000-7000-8000-0000000000e5");

    private CommunityPostRepository posts;
    private PostLikeRepository likes;
    private PostCommentRepository comments;
    private SocialAccessPolicy policy;
    private CommunityPostService service;

    @BeforeEach
    void setUp() {
        posts = mock(CommunityPostRepository.class);
        likes = mock(PostLikeRepository.class);
        comments = mock(PostCommentRepository.class);
        policy = mock(SocialAccessPolicy.class);
        service = new CommunityPostService(posts, likes, comments, policy, new ObjectMapper());
    }

    private static CommunityPostEntity post(UUID id, UUID owner, boolean isPublic) {
        return CommunityPostEntity.builder().id(id).accountId(owner).title("cũ").content("cũ")
                .mediaUrls("[]").isPublic(isPublic).build();
    }

    private static void assertCode(Throwable t, ErrorCode code) {
        assertThat(t).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // ---- BUG-SOCIAL-001 ----

    @Test
    void listSharedItineraries_usesItineraryOnlyQuery_notTheGeneralFeed() {
        when(posts.findPublicSharedItineraries(any())).thenReturn(new PageImpl<>(List.of()));

        service.listSharedItineraries(2, 5);

        verify(posts).findPublicSharedItineraries(PageRequest.of(2, 5));
        verify(posts, never()).findPublicFeed(any());
    }

    @Test
    void listPublic_usesGeneralFeedQuery_notTheItineraryOnlyOne() {
        when(posts.findPublicFeed(any())).thenReturn(new PageImpl<>(List.of()));

        service.listPublic(0, 10);

        verify(posts).findPublicFeed(PageRequest.of(0, 10));
        verify(posts, never()).findPublicSharedItineraries(any());
    }

    @Test
    void listByAuthor_filtersByAuthor() {
        when(posts.findByAuthor(any(), any())).thenReturn(new PageImpl<>(List.of()));

        service.listByAuthor(ME, 1, 3);

        verify(posts).findByAuthor(ME, PageRequest.of(1, 3));
    }

    // ---- tạo / chia sẻ ----

    @Test
    void create_withItinerary_requiresOwnership() {
        doThrow(new ApiException(ErrorCode.ITINERARY_NOT_FOUND)).when(policy).requireOwnedItinerary(ITINERARY, OTHER);

        assertThatThrownBy(() -> service.create(OTHER, "t", "c", List.of(), true, ITINERARY))
                .satisfies(t -> assertCode(t, ErrorCode.ITINERARY_NOT_FOUND));

        verify(posts, never()).save(any());
    }

    @Test
    void create_withoutItinerary_defaultsToPublic_andTrimsTitle() {
        when(posts.save(any())).thenAnswer(i -> i.getArgument(0));

        CommunityPostEntity created = service.create(ME, "  Đà Lạt  ", "nội dung", null, null, null);

        assertThat(created.isPublic()).isTrue();
        assertThat(created.getTitle()).isEqualTo("Đà Lạt");
        assertThat(created.getItineraryId()).isNull();
        assertThat(created.getMediaUrls()).isEqualTo("[]");
        verify(policy, never()).requireOwnedItinerary(any(), any());
    }

    @Test
    void create_invalidFields_areRejected_andNothingIsSaved() {
        assertThatThrownBy(() -> service.create(ME, " ", "c", List.of(), true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(ME, "a".repeat(501), "c", List.of(), true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(ME, "t", " ", List.of(), true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(ME, "t", "c".repeat(10001), List.of(), true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(ME, "t", "c", java.util.Collections.nCopies(11, "https://a/1.png"),
                true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
        assertThatThrownBy(() -> service.create(ME, "t", "c", List.of(" "), true, null))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(posts, never()).save(any());
    }

    @Test
    void create_privatePostWithOwnedItinerary_keepsPrivate() {
        when(posts.save(any())).thenAnswer(i -> i.getArgument(0));

        CommunityPostEntity created = service.create(ME, "t", "c", List.of("https://img/1.jpg"), false, ITINERARY);

        assertThat(created.isPublic()).isFalse();
        assertThat(created.getItineraryId()).isEqualTo(ITINERARY);
        assertThat(service.mediaUrlsOf(created)).containsExactly("https://img/1.jpg");
    }

    // ---- sửa / xoá ----

    @Test
    void update_byOwner_changesFields_andKeepsVisibilityWhenNull() {
        CommunityPostEntity p = post(POST, ME, true);
        when(policy.requireOwnedPost(POST, ME)).thenReturn(p);
        when(posts.save(any())).thenAnswer(i -> i.getArgument(0));

        CommunityPostEntity updated = service.update(POST, ME, "  mới ", "nội dung mới", List.of("u"), null);

        assertThat(updated.getTitle()).isEqualTo("mới");
        assertThat(updated.getContent()).isEqualTo("nội dung mới");
        assertThat(updated.isPublic()).isTrue();
        assertThat(service.mediaUrlsOf(updated)).containsExactly("u");
    }

    @Test
    void update_canSwitchToPrivate() {
        when(policy.requireOwnedPost(POST, ME)).thenReturn(post(POST, ME, true));
        when(posts.save(any())).thenAnswer(i -> i.getArgument(0));

        assertThat(service.update(POST, ME, "t", "c", List.of(), false).isPublic()).isFalse();
    }

    @Test
    void update_byNonOwner_isRejected_andNothingIsSaved() {
        doThrow(new ApiException(ErrorCode.UNAUTHORIZED)).when(policy).requireOwnedPost(POST, OTHER);

        assertThatThrownBy(() -> service.update(POST, OTHER, "t", "c", List.of(), true))
                .satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(posts, never()).save(any());
    }

    @Test
    void delete_byOwner_deletes() {
        CommunityPostEntity p = post(POST, ME, true);
        when(policy.requireOwnedPost(POST, ME)).thenReturn(p);

        service.delete(POST, ME);

        verify(posts).delete(p);
    }

    @Test
    void delete_byNonOwner_isRejected_andNothingIsDeleted() {
        doThrow(new ApiException(ErrorCode.UNAUTHORIZED)).when(policy).requireOwnedPost(POST, OTHER);

        assertThatThrownBy(() -> service.delete(POST, OTHER)).satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(posts, never()).delete(any());
    }

    @Test
    void get_delegatesVisibilityToPolicy() {
        doThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND)).when(policy).requireVisiblePost(POST, OTHER);

        assertThatThrownBy(() -> service.get(POST, OTHER)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));
    }

    // ---- thống kê theo lô ----

    @Test
    void batchStats_fillsZeroForPostsWithoutLikesOrComments_andMarksLikedOnes() {
        when(likes.countByPostIds(any())).thenReturn(List.of(count(POST, 3)));
        when(comments.countByPostIds(any())).thenReturn(List.of(count(POST, 2)));
        when(likes.findLikedPostIds(ME, List.of(POST, POST_2))).thenReturn(List.of(POST_2));

        Map<UUID, CommunityPostService.PostStats> stats = service.statsOf(List.of(POST, POST_2), ME);

        assertThat(stats.get(POST)).isEqualTo(new CommunityPostService.PostStats(3, 2, false));
        assertThat(stats.get(POST_2)).isEqualTo(new CommunityPostService.PostStats(0, 0, true));
    }

    @Test
    void batchStats_emptyInput_runsNoQuery() {
        assertThat(service.statsOf(List.<UUID>of(), ME)).isEmpty();

        verify(likes, never()).countByPostIds(any());
        verify(comments, never()).countByPostIds(any());
    }

    @Test
    void feedPagination_isDelegatedToDatabaseWithRequestedPage() {
        var captor = forClass(Pageable.class);
        when(posts.findPublicFeed(any())).thenReturn(new PageImpl<>(List.of()));

        service.listPublic(3, 7);

        verify(posts).findPublicFeed(captor.capture());
        assertThat(captor.getValue().getPageNumber()).isEqualTo(3);
        assertThat(captor.getValue().getPageSize()).isEqualTo(7);
    }

    private static PostLikeRepository.PostCount count(UUID postId, long total) {
        return new PostLikeRepository.PostCount() {
            @Override
            public UUID getPostId() {
                return postId;
            }

            @Override
            public long getTotal() {
                return total;
            }
        };
    }
}
