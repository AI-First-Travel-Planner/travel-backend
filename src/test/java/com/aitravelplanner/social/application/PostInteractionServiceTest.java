package com.aitravelplanner.social.application;

import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.social.persistence.CommunityPostRepository;
import com.aitravelplanner.social.persistence.PostCommentEntity;
import com.aitravelplanner.social.persistence.PostCommentRepository;
import com.aitravelplanner.social.persistence.PostLikeRepository;
import com.aitravelplanner.social.persistence.SavedItineraryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Phân quyền ở tầng service: mọi thao tác trên bài đều hỏi {@link SocialAccessPolicy} trước, bị từ chối thì không ghi
 * gì vào CSDL (BUG-SOCIAL-002/003/004 và quyền lưu lịch trình).
 */
class PostInteractionServiceTest {

    private static final UUID ME = UUID.fromString("0192f000-0000-7000-8000-0000000000a1");
    private static final UUID OTHER = UUID.fromString("0192f000-0000-7000-8000-0000000000b2");
    private static final UUID POST = UUID.fromString("0192f000-0000-7000-8000-0000000000c3");
    private static final UUID OTHER_POST = UUID.fromString("0192f000-0000-7000-8000-0000000000c4");
    private static final UUID COMMENT = UUID.fromString("0192f000-0000-7000-8000-0000000000d4");
    private static final UUID ITINERARY = UUID.fromString("0192f000-0000-7000-8000-0000000000e5");

    private PostLikeRepository likes;
    private PostCommentRepository comments;
    private CommunityPostRepository posts;
    private SavedItineraryRepository saved;
    private SocialAccessPolicy policy;
    private PostInteractionService service;

    @BeforeEach
    void setUp() {
        likes = mock(PostLikeRepository.class);
        comments = mock(PostCommentRepository.class);
        posts = mock(CommunityPostRepository.class);
        saved = mock(SavedItineraryRepository.class);
        policy = mock(SocialAccessPolicy.class);
        service = new PostInteractionService(likes, comments, posts, saved, policy);
    }

    private void postHidden(UUID viewer) {
        doThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND)).when(policy).requireVisiblePost(POST, viewer);
    }

    private static PostCommentEntity comment(UUID postId, UUID author) {
        return PostCommentEntity.builder().id(COMMENT).postId(postId).accountId(author).content("cũ")
                .createdAt(LocalDateTime.now()).updatedAt(LocalDateTime.now()).build();
    }

    private static void assertCode(Throwable t, ErrorCode code) {
        assertThat(t).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    // ---- BUG-SOCIAL-003 · like / unlike ----

    @Test
    void like_onHiddenPost_isRejected_andWritesNothing() {
        postHidden(OTHER);

        assertThatThrownBy(() -> service.like(POST, OTHER)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verifyNoInteractions(likes);
    }

    @Test
    void unlike_onHiddenPost_isRejected_andDeletesNothing() {
        postHidden(OTHER);

        assertThatThrownBy(() -> service.unlike(POST, OTHER)).satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verifyNoInteractions(likes);
    }

    @Test
    void like_isIdempotent_insertIsConflictSafe_andReturnsCurrentCount() {
        when(likes.countByPostId(POST)).thenReturn(1L);

        PostInteractionService.LikeState first = service.like(POST, ME);
        PostInteractionService.LikeState second = service.like(POST, ME);

        assertThat(first).isEqualTo(second).isEqualTo(new PostInteractionService.LikeState(POST, 1, true));
        verify(likes, org.mockito.Mockito.times(2)).insertIfAbsent(any(), org.mockito.ArgumentMatchers.eq(POST),
                org.mockito.ArgumentMatchers.eq(ME), any());
    }

    @Test
    void unlike_isIdempotent() {
        when(likes.countByPostId(POST)).thenReturn(0L);

        assertThat(service.unlike(POST, ME)).isEqualTo(new PostInteractionService.LikeState(POST, 0, false));
        assertThat(service.unlike(POST, ME)).isEqualTo(new PostInteractionService.LikeState(POST, 0, false));
    }

    // ---- BUG-SOCIAL-002 · đọc bình luận ----

    @Test
    void listComments_onHiddenPost_isRejected_andNeverQueriesComments() {
        postHidden(OTHER);

        assertThatThrownBy(() -> service.listComments(POST, OTHER, 0, 20))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verifyNoInteractions(comments);
    }

    // ---- BUG-SOCIAL-004 · bình luận ----

    @Test
    void addComment_onHiddenPost_isRejected_andNothingIsSaved() {
        postHidden(OTHER);

        assertThatThrownBy(() -> service.addComment(POST, OTHER, null, "xin chào"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_blankContent_isRejected() {
        assertThatThrownBy(() -> service.addComment(POST, ME, null, "  "))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_tooLongContent_isRejected() {
        String tooLong = "a".repeat(2001);
        assertThatThrownBy(() -> service.addComment(POST, ME, null, tooLong))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_replyToCommentOfAnotherPost_isRejected() {
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(OTHER_POST, OTHER)));

        assertThatThrownBy(() -> service.addComment(POST, ME, COMMENT, "trả lời"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_replyToCommentOfHiddenPost_isNotFound_notValidationFailed() {
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(OTHER_POST, OTHER)));
        doThrow(new ApiException(ErrorCode.COMMON_NOT_FOUND)).when(policy).requireVisiblePost(OTHER_POST, ME);

        assertThatThrownBy(() -> service.addComment(POST, ME, COMMENT, "trả lời"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_replyToMissingParent_isNotFound() {
        when(comments.findById(COMMENT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.addComment(POST, ME, COMMENT, "trả lời"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    void addComment_trimsContent_andLinksParent() {
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(POST, OTHER)));
        when(comments.save(any())).thenAnswer(i -> i.getArgument(0));

        PostCommentEntity saved = service.addComment(POST, ME, COMMENT, "  trả lời  ");

        assertThat(saved.getContent()).isEqualTo("trả lời");
        assertThat(saved.getParentCommentId()).isEqualTo(COMMENT);
        assertThat(saved.getAccountId()).isEqualTo(ME);
    }

    // ---- sửa / xoá bình luận ----

    @Test
    void editComment_byAuthor_updatesContent() {
        PostCommentEntity c = comment(POST, ME);
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(c));
        when(comments.save(any())).thenAnswer(i -> i.getArgument(0));

        PostCommentEntity edited = service.editComment(POST, COMMENT, ME, " mới ");

        assertThat(edited.getContent()).isEqualTo("mới");
    }

    @Test
    void editComment_byOtherUser_isForbidden_andNotSaved() {
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(POST, ME)));

        assertThatThrownBy(() -> service.editComment(POST, COMMENT, OTHER, "sửa trộm"))
                .satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(comments, never()).save(any());
    }

    @Test
    void editComment_onHiddenPost_isNotFound() {
        postHidden(OTHER);

        assertThatThrownBy(() -> service.editComment(POST, COMMENT, OTHER, "x"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).save(any());
    }

    @Test
    void editComment_blankContent_isRejected() {
        assertThatThrownBy(() -> service.editComment(POST, COMMENT, ME, " "))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_VALIDATION_FAILED));
    }

    @Test
    void editComment_commentOfAnotherPost_isNotFound() {
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(OTHER_POST, ME)));

        assertThatThrownBy(() -> service.editComment(POST, COMMENT, ME, "x"))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));
    }

    @Test
    void deleteComment_byAuthor_deletes() {
        PostCommentEntity c = comment(POST, ME);
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(c));

        service.deleteComment(POST, COMMENT, ME);

        verify(comments).delete(c);
    }

    @Test
    void deleteComment_byOtherOnVisiblePost_isForbidden_andNotDeleted() {
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(POST, ME)));

        assertThatThrownBy(() -> service.deleteComment(POST, COMMENT, OTHER))
                .satisfies(t -> assertCode(t, ErrorCode.UNAUTHORIZED));

        verify(comments, never()).delete(any());
    }

    @Test
    void deleteComment_byOtherOnHiddenPost_isNotFound_notForbidden() {
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(POST, ME)));
        postHidden(OTHER);

        assertThatThrownBy(() -> service.deleteComment(POST, COMMENT, OTHER))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).delete(any());
    }

    @Test
    void deleteComment_wrongPost_isNotFound() {
        when(posts.existsById(POST)).thenReturn(true);
        when(comments.findById(COMMENT)).thenReturn(Optional.of(comment(OTHER_POST, ME)));

        assertThatThrownBy(() -> service.deleteComment(POST, COMMENT, ME))
                .satisfies(t -> assertCode(t, ErrorCode.COMMON_NOT_FOUND));

        verify(comments, never()).delete(any());
    }

    // ---- lưu lịch trình ----

    @Test
    void saveItinerary_withoutAccess_isRejected_andNothingIsInserted() {
        doThrow(new ApiException(ErrorCode.ITINERARY_NOT_FOUND)).when(policy)
                .requireAccessibleItinerary(ITINERARY, OTHER);

        assertThatThrownBy(() -> service.saveItinerary(ITINERARY, OTHER))
                .satisfies(t -> assertCode(t, ErrorCode.ITINERARY_NOT_FOUND));

        verifyNoInteractions(saved);
    }

    @Test
    void saveItinerary_withAccess_insertsConflictSafe_andIsIdempotent() {
        assertThat(service.saveItinerary(ITINERARY, ME)).isEqualTo(new PostInteractionService.SaveState(ITINERARY, true));
        assertThat(service.saveItinerary(ITINERARY, ME)).isEqualTo(new PostInteractionService.SaveState(ITINERARY, true));

        verify(saved, org.mockito.Mockito.times(2)).insertIfAbsent(any(), org.mockito.ArgumentMatchers.eq(ME),
                org.mockito.ArgumentMatchers.eq(ITINERARY), any());
    }

    @Test
    void unsaveItinerary_isIdempotent_evenForUnknownItinerary() {
        assertThat(service.unsaveItinerary(ITINERARY, ME)).isEqualTo(new PostInteractionService.SaveState(ITINERARY, false));
        assertThat(service.unsaveItinerary(ITINERARY, ME)).isEqualTo(new PostInteractionService.SaveState(ITINERARY, false));

        verify(saved, org.mockito.Mockito.times(2)).deleteSaved(ME, ITINERARY);
    }
}
