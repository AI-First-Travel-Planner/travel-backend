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
import com.aitravelplanner.itinerary.application.TripPlaceQueries;
import com.aitravelplanner.itinerary.application.TripPlaceQueries.CustomPlace;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaRef;
import com.aitravelplanner.trip.api.dto.DestinationPhotoResponse;
import com.aitravelplanner.trip.application.DestinationPhotoService;
import com.aitravelplanner.trip.application.DestinationPhotoService.SignedPhoto;
import com.aitravelplanner.trip.application.DestinationService;
import com.aitravelplanner.trip.application.TripDirectory;
import com.aitravelplanner.trip.application.TripMemberService;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.trip.domain.Destination;
import com.aitravelplanner.trip.domain.Trip;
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
    static final String HIDDEN = "Tin nhắn từ người bạn đã chặn";
    private static final int MAX_PARTICIPANTS = TripMemberService.MAX_MEMBERS - 1;

    private final ChatConversationRepository conversationRows;
    private final ChatMessageRepository messages;
    private final CommunityChatQueries community;
    private final MediaService media;
    private final PlaceService places;
    private final DestinationService destinations;
    private final DestinationPhotoService photos;
    private final TripDirectory trips;
    private final TripPlaceQueries tripPlaces;

    public ChatViews(ChatConversationRepository conversationRows, ChatMessageRepository messages,
                     CommunityChatQueries community, MediaService media, PlaceService places,
                     DestinationService destinations, DestinationPhotoService photos, TripDirectory trips,
                     TripPlaceQueries tripPlaces) {
        this.conversationRows = conversationRows;
        this.messages = messages;
        this.community = community;
        this.media = media;
        this.places = places;
        this.destinations = destinations;
        this.photos = photos;
        this.trips = trips;
        this.tripPlaces = tripPlaces;
    }

    ChatMessage message(Row row, ChatLens lens) {
        return messages(List.of(row), lens).get(0);
    }

    /** Giữ thứ tự {@code rows}. */
    List<ChatMessage> messages(List<Row> rows, ChatLens lens) {
        UUID viewer = lens.viewer();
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
            if (lens.hides(r)) {
                out.add(new ChatMessage(r.id(), r.conversationId(), null, r.seq(), r.syncSeq(), r.kind().value(),
                        senders.get(r.senderId()), false, null, null, false, null, null, false, null, 0, false,
                        r.recalled(), true, r.createdAt()));
                continue;
            }
            MediaRef image = r.mediaId() == null ? null : images.get(r.mediaId());
            PostCard post = r.postId() == null ? null : content.posts().get(r.postId());
            Hearts h = hearts.getOrDefault(r.id(), Hearts.NONE);
            out.add(new ChatMessage(r.id(), r.conversationId(), mine ? r.clientMessageId() : null, r.seq(),
                    r.syncSeq(), r.kind().value(), r.senderId() == null ? null : senders.get(r.senderId()), mine,
                    r.text(), image, r.kind() == MessageKind.IMAGE && !r.recalled() && image == null,
                    content.place(r), post, r.kind() == MessageKind.POST && !r.recalled() && post == null,
                    reply(r.replyToId() == null ? null : replies.get(r.replyToId()), content, lens), h.count(),
                    h.isMine(), r.recalled(), false, r.createdAt()));
        }
        return out;
    }

    /** Tin gốc gửi trước mốc vào của người đọc ⇒ {@code null}. */
    private static ChatMessage.ReplyRef reply(Row r, Content content, ChatLens lens) {
        return r == null || !lens.sees(r) ? null : new ChatMessage.ReplyRef(r.id(), r.seq(),
                lens.hides(r) ? HIDDEN : content.preview(r), r.senderId(), lens.viewer().equals(r.senderId()),
                r.recalled());
    }

    Conversation conversation(ChatConversationRepository.Row row, UUID viewer) {
        return conversations(List.of(row), viewer).get(0);
    }

    List<Conversation> conversations(List<ChatConversationRepository.Row> rows, UUID viewer) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<UUID, Row> last = messages.lastOf(rows.stream().map(ChatConversationRepository.Row::id).toList(), viewer,
                community.blockedEitherWay(viewer));
        Content content = content(last.values(), viewer);
        List<ChatConversationRepository.Row> groups = rows.stream().filter(ChatConversationRepository.Row::isGroup)
                .toList();
        Map<UUID, List<UUID>> members = conversationRows.membersOf(ids(groups, ChatConversationRepository.Row::id));
        Map<UUID, Trip> tripsById = trips.findAll(ids(groups, ChatConversationRepository.Row::tripId));
        Map<UUID, List<SignedPhoto>> covers = groups.isEmpty() ? Map.of() : photos.byDestination();
        Map<UUID, ProfileSummary> people = community.summaries(Stream.concat(
                ids(rows, ChatConversationRepository.Row::otherId).stream(),
                members.values().stream().flatMap(List::stream)).distinct().toList(), viewer);
        List<Conversation> out = new ArrayList<>();
        for (ChatConversationRepository.Row c : rows) {
            ProfileSummary other = c.otherId() == null ? null : people.get(c.otherId());
            Row m = last.get(c.id());
            Trip trip = c.isGroup() ? tripsById.get(c.tripId()) : null;
            List<ProfileSummary> participants = c.isGroup() ? members.getOrDefault(c.id(), List.of()).stream()
                    .filter(a -> !a.equals(viewer)).map(people::get).filter(Objects::nonNull).limit(MAX_PARTICIPANTS)
                    .toList() : other == null ? List.of() : List.of(other);
            out.add(new Conversation(c.id(), c.isGroup() ? Conversation.KIND_TRIP_GROUP : Conversation.KIND_DIRECT,
                    c.tripId(), c.isGroup() ? title(trip) : title(other), participants, cover(trip, covers), m == null ? null : new Conversation.LastMessage(m.id(), m.seq(),
                    m.kind().value(), content.preview(m), m.senderId(), viewer.equals(m.senderId()), m.createdAt(),
                    m.recalled()), c.unread(), c.isMuted(), c.isGroup() || c.otherId() != null,
                    c.lastSyncSeq(), c.createdAt()));
        }
        return out;
    }

    /** Tên nhóm: các điểm đến theo thứ tự đi. */
    static String title(Trip trip) {
        return trip == null ? "" : trip.destinations().stream().map(Trip.Stop::name).collect(Collectors.joining(" · "));
    }

    private static DestinationPhotoResponse cover(Trip trip, Map<UUID, List<SignedPhoto>> covers) {
        List<SignedPhoto> found = trip == null || trip.destinations().isEmpty() ? List.of()
                : covers.getOrDefault(trip.destinations().getFirst().destinationId(), List.of());
        return found.isEmpty() ? null : DestinationPhotoResponse.thumbnail(found.getFirst());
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
        Map<UUID, CustomPlace> own = tripPlaces.customPlaces(ids(rows, Row::customPlaceId));
        if (own.isEmpty() && rows.stream().allMatch(r -> r.placeId() == null)) {
            return new Content(posts, Map.of(), Map.of(), Map.of());
        }
        Map<UUID, String> names = destinations.all().stream()
                .collect(Collectors.toMap(Destination::id, Destination::name));
        // Đọc điểm đến lúc gửi trước; nơi đã chuyển điểm đến thì tìm ở mọi điểm đến. Gồm cả nơi đã ngừng dùng.
        Map<UUID, Place> found = places.placesById(ids(rows, Row::destinationId));
        boolean all = rows.stream().allMatch(r -> r.placeId() == null || found.containsKey(r.placeId()));
        return new Content(posts, all ? found : places.placesById(names.keySet()), own, names);
    }

    private static <T> List<UUID> ids(Collection<T> rows, java.util.function.Function<T, UUID> id) {
        return rows.stream().map(id).filter(Objects::nonNull).distinct().toList();
    }

    /** Nơi, bài của một lô tin. */
    private record Content(Map<UUID, PostCard> posts, Map<UUID, Place> places, Map<UUID, CustomPlace> own,
                           Map<UUID, String> destinationNames) {

        ChatMessage.PlaceRef place(Row r) {
            CustomPlace mine = r.customPlaceId() == null ? null : own.get(r.customPlaceId());
            if (mine != null) {
                return new ChatMessage.PlaceRef(mine.id(), mine.name(), mine.kind(), mine.address(),
                        mine.destinationId(), destinationNames.get(mine.destinationId()));
            }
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
                    ChatMessage.PlaceRef p = place(r);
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
