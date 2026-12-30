package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.domain.ChatMessage;
import com.aitravelplanner.chat.domain.Conversation;
import com.aitravelplanner.chat.domain.MessageKind;
import com.aitravelplanner.chat.domain.Previews;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Hearts;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Row;
import com.aitravelplanner.community.application.CommunityChatQueries;
import com.aitravelplanner.community.domain.PostCard;
import com.aitravelplanner.community.domain.PostKind;
import com.aitravelplanner.community.domain.ProfileSummary;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.place.domain.Place;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Dựng cuộc, tin như một người đọc cụ thể thấy, theo lô (TASK-193 FR-T193-5, 8). Quyền xem bài hỏi theo người đọc mỗi
 * lần dựng; URL ảnh ký mỗi lần. Gọi trong giao dịch đang mở.
 */
@Component
public class ChatViews {

    static final String UNNAMED = "Một người dùng";
    static final String DELETED = "Người dùng đã xoá";

    private final ChatMessageRepository messages;
    private final CommunityChatQueries community;
    private final MediaService media;
    private final PlaceService places;
    private final DestinationService destinations;

    public ChatViews(ChatMessageRepository messages, CommunityChatQueries community, MediaService media,
                     PlaceService places, DestinationService destinations) {
        this.messages = messages;
        this.community = community;
        this.media = media;
        this.places = places;
        this.destinations = destinations;
    }

    ChatMessage message(Row row, UUID viewer) {
        return messages(List.of(row), viewer).get(0);
    }

    /** Giữ thứ tự {@code rows}. */
    List<ChatMessage> messages(List<Row> rows, UUID viewer) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Row> replies = messages.findAll(ids(rows, Row::replyToId));
        Content content = content(Stream.concat(rows.stream(), replies.values().stream()).toList(), viewer);
        Map<UUID, MediaRef> images = media.refs(ids(rows, Row::mediaId));
        Map<UUID, ProfileSummary> senders = community.summaries(ids(rows, Row::senderId), viewer);
        Map<UUID, Hearts> hearts = messages.heartsOf(rows.stream().map(Row::id).toList(), viewer);
        List<ChatMessage> out = new ArrayList<>();
        for (Row r : rows) {
            boolean mine = viewer.equals(r.senderId());
            MediaRef image = r.mediaId() == null ? null : images.get(r.mediaId());
            PostCard post = r.postId() == null ? null : content.posts().get(r.postId());
            Hearts h = hearts.getOrDefault(r.id(), Hearts.NONE);
            out.add(new ChatMessage(r.id(), r.conversationId(), mine ? r.clientMessageId() : null, r.seq(),
                    r.syncSeq(), r.kind().value(), r.senderId() == null ? null : senders.get(r.senderId()), mine,
                    r.text(), image, r.kind() == MessageKind.IMAGE && !r.recalled() && image == null,
                    content.place(r), post, r.kind() == MessageKind.POST && !r.recalled() && post == null,
                    reply(r.replyToId() == null ? null : replies.get(r.replyToId()), content, viewer), h.count(),
                    h.isMine(), r.recalled(), r.createdAt()));
        }
        return out;
    }

    private static ChatMessage.ReplyRef reply(Row r, Content content, UUID viewer) {
        return r == null ? null : new ChatMessage.ReplyRef(r.id(), r.seq(), content.preview(r), r.senderId(),
                viewer.equals(r.senderId()), r.recalled());
    }

    Conversation conversation(ChatConversationRepository.Row row, UUID viewer) {
        return conversations(List.of(row), viewer).get(0);
    }

    List<Conversation> conversations(List<ChatConversationRepository.Row> rows, UUID viewer) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Row> last = messages.lastOf(rows.stream().map(ChatConversationRepository.Row::id).toList());
        Content content = content(last.values(), viewer);
        Map<UUID, ProfileSummary> people = community.summaries(ids(rows, ChatConversationRepository.Row::otherId),
                viewer);
        List<Conversation> out = new ArrayList<>();
        for (ChatConversationRepository.Row c : rows) {
            ProfileSummary other = c.otherId() == null ? null : people.get(c.otherId());
            Row m = last.get(c.id());
            out.add(new Conversation(c.id(), Conversation.KIND_DIRECT, title(other), other == null ? List.of()
                    : List.of(other), m == null ? null : new Conversation.LastMessage(m.id(), m.seq(),
                    m.kind().value(), content.preview(m), m.senderId(), viewer.equals(m.senderId()), m.createdAt(),
                    m.recalled()), c.unread(), c.isMuted(), c.otherId() != null, c.lastSyncSeq(), c.createdAt()));
        }
        return out;
    }

    /** Tên cuộc: {@code null} ⇒ người kia đã xoá tài khoản. */
    static String title(ProfileSummary other) {
        if (other == null) {
            return DELETED;
        }
        return other.displayName() == null ? UNNAMED : other.displayName();
    }

    private Content content(Collection<Row> rows, UUID viewer) {
        Map<UUID, PostCard> posts = community.postCards(ids(rows, Row::postId), viewer);
        if (rows.stream().allMatch(r -> r.placeId() == null)) {
            return new Content(posts, Map.of(), Map.of());
        }
        Map<UUID, String> names = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        // Đọc điểm đến lúc gửi trước; nơi đã chuyển điểm đến thì tìm ở mọi điểm đến. Gồm cả nơi đã ngừng dùng.
        Map<UUID, Place> found = places.placesById(ids(rows, Row::destinationId));
        boolean all = rows.stream().allMatch(r -> r.placeId() == null || found.containsKey(r.placeId()));
        return new Content(posts, all ? found : places.placesById(names.keySet()), names);
    }

    private static <T> List<UUID> ids(Collection<T> rows, java.util.function.Function<T, UUID> id) {
        return rows.stream().map(id).filter(Objects::nonNull).distinct().toList();
    }

    /** Nơi, bài của một lô tin. */
    private record Content(Map<UUID, PostCard> posts, Map<UUID, Place> places, Map<UUID, String> destinationNames) {

        ChatMessage.PlaceRef place(Row r) {
            Place p = r.placeId() == null ? null : places.get(r.placeId());
            return p == null ? null : new ChatMessage.PlaceRef(p.id(), p.name(), p.type().value(), p.address(),
                    p.destinationId(), destinationNames.get(p.destinationId()));
        }

        String preview(Row r) {
            if (r.recalled()) {
                return Previews.RECALLED;
            }
            if (r.text() != null) {
                return Previews.of(r.text());
            }
            return switch (r.kind()) {
                case TEXT -> "";
                case IMAGE -> Previews.IMAGE;
                case PLACE -> {
                    Place p = places.get(r.placeId());
                    yield p == null ? Previews.PLACE : Previews.of("Đã gửi " + p.name());
                }
                case POST -> {
                    PostCard card = posts.get(r.postId());
                    yield card == null ? Previews.POST : Previews.of(
                            (PostKind.CHECK_IN.value().equals(card.kind()) ? "Đã gửi bài ở " : "Đã gửi chuyến ")
                                    + card.title());
                }
            };
        }
    }
}
