package com.aitravelplanner.community.application;

import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiError;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.api.FieldErrorItem;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.community.domain.CommunityEvents;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.community.persistence.PostCommentRepository;
import com.aitravelplanner.community.persistence.PostCommentRepository.Likes;
import com.aitravelplanner.community.persistence.PostCommentRepository.Row;
import com.aitravelplanner.community.persistence.PostRepository;
import com.aitravelplanner.community.persistence.SharedTripRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Bình luận một tầng trả lời trên bài đăng (FR-BE-54, TASK-057, TASK-188). Mọi thao tác kiểm quyền xem bài
 * ({@link VisiblePosts}); không có ⇒ {@code 404 COMMUNITY_POST_NOT_FOUND}. Log chỉ id, không log nội dung.
 */
@Service
public class PostCommentService {

    /** Độ dài nội dung sau khi cắt khoảng trắng, đếm theo ký tự ({@code community-api.md} §2.8). */
    public static final int MAX_CONTENT = 300;

    private final VisiblePosts posts;
    private final PostCommentRepository comments;
    private final CommunityAccess access;
    private final TransactionTemplate tx;
    private final ApplicationEventPublisher events;

    public PostCommentService(VisiblePosts posts, PostCommentRepository comments, CommunityAccess access,
                              TransactionTemplate tx, ApplicationEventPublisher events) {
        this.events = events;
        this.posts = posts;
        this.comments = comments;
        this.access = access;
        this.tx = tx;
    }

    /**
     * Gốc cũ trước, phân trang theo gốc; mỗi gốc tối đa {@link PostCommentRepository#MAX_REPLIES} câu trả lời. Bỏ tác
     * giả chặn hai chiều và bình luận người gọi đã báo cáo (gốc bị bỏ ⇒ trả lời của nó cũng không hiện).
     */
    public Page list(AccountRef viewer, String rawPostId, int limit, int offset) {
        UUID postId = parsePost(rawPostId);
        return tx.execute(s -> {
            UUID owner = visiblePost(postId, viewer.id()).ownerId();
            SharedTripRepository.Page<Row> roots = comments.pageRoots(postId, viewer.id(), limit, offset);
            List<Row> replies = comments.repliesOf(roots.items().stream().map(Row::id).toList(), viewer.id());
            Map<UUID, ProfileSummary> authors = access.summaries(Stream.concat(roots.items().stream(),
                    replies.stream()).map(Row::authorId).distinct().toList(), viewer.id());
            Map<UUID, Likes> likes = comments.likesOf(Stream.concat(roots.items().stream(), replies.stream())
                    .map(Row::id).toList(), viewer.id());
            Map<UUID, List<Comment>> repliesByRoot = new LinkedHashMap<>();
            for (Row r : replies) {
                repliesByRoot.computeIfAbsent(r.parentCommentId(), k -> new ArrayList<>())
                        .add(toComment(r, authors.get(r.authorId()), viewer.id(), owner,
                                likes.getOrDefault(r.id(), Likes.NONE), null));
            }
            List<Comment> items = roots.items().stream()
                    .map(r -> toComment(r, authors.get(r.authorId()), viewer.id(), owner,
                            likes.getOrDefault(r.id(), Likes.NONE),
                            List.copyOf(repliesByRoot.getOrDefault(r.id(), List.of()))))
                    .toList();
            return new Page(items, limit, offset, roots.total());
        });
    }

    /**
     * Viết bình luận (FR-T057-2). {@code replyToCommentId} là câu trả lời ⇒ gắn vào gốc của nó; không có hoặc thuộc bài
     * khác ⇒ {@code 422 COMMUNITY_COMMENT_PARENT_INVALID}. Gọi trong giao dịch của {@code Idempotency-Key}.
     */
    public Comment create(AccountRef viewer, String rawPostId, String rawContent, String rawReplyTo) {
        List<FieldErrorItem> errors = new ArrayList<>();
        String content = rawContent == null ? null : rawContent.strip();
        // NUL: Postgres không lưu được trong văn bản ⇒ lỗi dữ liệu vào, không để tới lúc ghi.
        if (content == null || content.isEmpty() || content.codePointCount(0, content.length()) > MAX_CONTENT
                || content.indexOf('\u0000') >= 0) {
            errors.add(fieldError("content"));
        }
        UUID replyTo = null;
        if (rawReplyTo != null) {
            replyTo = parseUuid(rawReplyTo);
            if (replyTo == null) {
                errors.add(fieldError("replyToCommentId"));
            }
        }
        if (!errors.isEmpty()) {
            throw new ApiException(ErrorCode.COMMON_VALIDATION_FAILED, Map.of(ApiError.DETAIL_FIELD_ERRORS, errors));
        }
        UUID postId = parsePost(rawPostId);
        UUID parentArg = replyTo;
        try {
            return tx.execute(s -> {
                PostRepository.Ref post = visiblePost(postId, viewer.id());
                UUID owner = post.ownerId();
                UUID root = null;
                UUID repliedTo = null;
                if (parentArg != null) {
                    // Bình luận người gọi không thấy (chặn hai chiều, đã báo cáo) coi như không có.
                    Row parent = comments.findVisible(parentArg, postId, viewer.id())
                            .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_COMMENT_PARENT_INVALID));
                    root = parent.parentCommentId() == null ? parent.id() : parent.parentCommentId();
                    repliedTo = parent.authorId();
                }
                Row row = new Row(UuidV7.next(), postId, viewer.id(), root, content,
                        Instant.now().truncatedTo(ChronoUnit.MILLIS));
                comments.insert(row, post.kind());
                events.publishEvent(new CommunityEvents.CommentCreated(postId, post.kind(), owner, row.id(),
                        viewer.id(), repliedTo, row.createdAt()));
                ProfileSummary author = access.summaries(List.of(viewer.id()), viewer.id()).get(viewer.id());
                return toComment(row, author, viewer.id(), owner, Likes.NONE, root == null ? List.of() : null);
            });
        } catch (DataIntegrityViolationException e) {
            if (!isForeignKeyViolation(e)) {
                throw e;
            }
            // Bài bỏ chia sẻ, bị xoá hoặc bình luận gốc bị xoá giữa lúc kiểm và lúc ghi: khoá ngoại chặn.
            throw new ApiException(parentArg == null ? ErrorCode.COMMUNITY_POST_NOT_FOUND
                    : ErrorCode.COMMUNITY_COMMENT_PARENT_INVALID);
        }
    }

    /** Người viết hoặc chủ bài xoá (FR-T057-4); khác, không có, không thuộc bài ⇒ {@code 404}. Trả thời điểm xoá. */
    public Instant delete(AccountRef viewer, String rawPostId, String rawCommentId) {
        UUID postId = parsePost(rawPostId);
        UUID commentId = parseUuid(rawCommentId);
        return tx.execute(s -> {
            UUID owner = visiblePost(postId, viewer.id()).ownerId();
            Row row = commentId == null ? null : comments.find(commentId, postId).orElse(null);
            if (row == null || !(row.authorId().equals(viewer.id()) || owner.equals(viewer.id()))) {
                throw new ApiException(ErrorCode.COMMUNITY_COMMENT_NOT_FOUND);
            }
            comments.delete(row.id());
            return Instant.now().truncatedTo(ChronoUnit.MILLIS);
        });
    }

    /** SQLState {@code 23503} (foreign_key_violation). */
    private static boolean isForeignKeyViolation(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof SQLException sql && "23503".equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Thích ({@code like = true}) hoặc bỏ thích bình luận (FR-T058-1, 2), tự idempotent. Bài không xem được ⇒
     * {@code 404 COMMUNITY_POST_NOT_FOUND}; bình luận không có, không thuộc bài, tác giả chặn hai chiều ⇒
     * {@code 404 COMMUNITY_COMMENT_NOT_FOUND}.
     */
    public LikeResult setLiked(AccountRef viewer, String rawPostId, String rawCommentId, boolean like) {
        UUID postId = parsePost(rawPostId);
        UUID commentId = parseUuid(rawCommentId);
        try {
            return tx.execute(s -> {
                visiblePost(postId, viewer.id());
                Row row = commentId == null ? null
                        : comments.findNotBlocked(commentId, postId, viewer.id()).orElse(null);
                if (row == null) {
                    throw new ApiException(ErrorCode.COMMUNITY_COMMENT_NOT_FOUND);
                }
                if (like) {
                    comments.like(row.id(), viewer.id(), Instant.now().truncatedTo(ChronoUnit.MILLIS));
                } else {
                    comments.unlike(row.id(), viewer.id());
                }
                return new LikeResult(like, comments.likeCount(row.id()));
            });
        } catch (DataIntegrityViolationException e) {
            if (!isForeignKeyViolation(e)) {
                throw e;
            }
            // Bình luận bị xoá giữa lúc kiểm và lúc ghi.
            throw new ApiException(ErrorCode.COMMUNITY_COMMENT_NOT_FOUND);
        }
    }

    private PostRepository.Ref visiblePost(UUID postId, UUID viewer) {
        return posts.find(postId, viewer)
                .orElseThrow(() -> new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND));
    }

    private static Comment toComment(Row r, ProfileSummary author, UUID viewer, UUID postOwner, Likes likes,
                                     List<Comment> replies) {
        boolean canDelete = r.authorId().equals(viewer) || postOwner.equals(viewer);
        return new Comment(r.id(), r.postId(), r.parentCommentId(), author, r.content(), likes.count(),
                likes.likedByViewer(), canDelete, replies, r.createdAt());
    }

    private static UUID parsePost(String raw) {
        UUID id = parseUuid(raw);
        if (id == null) {
            throw new ApiException(ErrorCode.COMMUNITY_POST_NOT_FOUND);
        }
        return id;
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return null;
        }
    }

    private static FieldErrorItem fieldError(String field) {
        return new FieldErrorItem(field, ErrorCode.COMMON_VALIDATION_FAILED.name(),
                ErrorCode.COMMON_VALIDATION_FAILED.messageVi());
    }

    /** {@code Comment} (§3.6). {@code replies}: {@code []} hoặc danh sách với gốc, {@code null} với câu trả lời. */
    public record Comment(UUID id, UUID postId, UUID parentCommentId, ProfileSummary author, String content,
                          int likeCount, boolean isLiked, boolean canDelete, List<Comment> replies,
                          Instant createdAt) {
    }

    public record LikeResult(boolean isLiked, int likeCount) {
    }

    public record Page(List<Comment> items, int limit, int offset, long total) {
    }
}
