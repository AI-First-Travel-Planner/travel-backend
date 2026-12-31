package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.domain.MessageKind;
import com.aitravelplanner.chat.persistence.ChatConversationRepository;
import com.aitravelplanner.chat.persistence.ChatConversationRepository.Locked;
import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Row;
import com.aitravelplanner.common.api.ApiException;
import com.aitravelplanner.common.api.ErrorCode;
import com.aitravelplanner.common.id.UuidV7;
import com.aitravelplanner.common.idempotency.IdempotencyInterceptor;
import com.aitravelplanner.common.text.SearchText;
import com.aitravelplanner.community.application.CommunityChatQueries;
import com.aitravelplanner.itinerary.application.TripPlaceQueries;
import com.aitravelplanner.media.application.MediaService;
import com.aitravelplanner.media.domain.MediaKind;
import com.aitravelplanner.place.application.PlaceService;
import com.aitravelplanner.place.domain.Place;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Phần ghi tin dùng chung cho gửi một cuộc và gửi nhiều người (TASK-193 FR-T193-4, TASK-194 FR-T194-3). Gọi trong giao
 * dịch đang mở, theo thứ tự khoá: người gửi → ảnh → cuộc theo id.
 */
@Component
class ChatSender {

    /** ⏳ CQ-E21. */
    static final int MAX_PER_MINUTE = 30;
    private static final Duration WINDOW = Duration.ofSeconds(60);
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private final ChatConversationRepository conversations;
    private final ChatMessageRepository messages;
    private final CommunityChatQueries community;
    private final MediaService media;
    private final PlaceService places;
    private final TripPlaceQueries tripPlaces;

    ChatSender(ChatConversationRepository conversations, ChatMessageRepository messages,
               CommunityChatQueries community, MediaService media, PlaceService places,
               TripPlaceQueries tripPlaces) {
        this.conversations = conversations;
        this.messages = messages;
        this.community = community;
        this.media = media;
        this.places = places;
        this.tripPlaces = tripPlaces;
    }

    /** Nội dung đã kiểm trường. */
    record Draft(String text, UUID mediaId, UUID placeId, UUID postId, UUID replyToId) {

        MessageKind kind() {
            return mediaId != null ? MessageKind.IMAGE : placeId != null ? MessageKind.PLACE
                    : postId != null ? MessageKind.POST : MessageKind.TEXT;
        }

        @Override
        public String toString() {
            return "Draft[]";
        }
    }

    /** Gọi sau {@link ChatMessageRepository#lockSender}: còn chỗ cho {@code count} tin nữa trong 60 giây. */
    void requireRoom(UUID sender, int count, Instant now) {
        List<Instant> recent = messages.sentSince(sender, now.minus(WINDOW));
        int over = recent.size() + count - MAX_PER_MINUTE;
        if (over > 0) {
            Instant free = recent.get(Math.min(over, recent.size()) - 1).plus(WINDOW);
            // chat-api.md §2.5: lỗi tự hết, gọi lại cùng khoá phải chạy lại
            IdempotencyInterceptor.doNotStoreResult();
            throw new ApiException(ErrorCode.COMMON_RATE_LIMITED, Map.of(),
                    Math.max(1, Duration.between(now, free).toSeconds() + 1));
        }
    }

    /** Nơi đi kèm tin: của danh mục, hoặc nơi tự thêm của chuyến. */
    record SentPlace(UUID placeId, UUID customPlaceId, UUID destinationId) {

        private static final SentPlace NONE = new SentPlace(null, null, null);
    }

    /**
     * Kiểm quyền gửi nơi, bài và bắt đầu giữ ảnh.
     *
     * @param tripId chuyến của nhóm, cho phép gửi cả nơi có trong lịch của chuyến; {@code null} ⇒ chỉ nơi đã lưu
     */
    SentPlace prepare(UUID sender, Draft d, UUID tripId) {
        if (d.mediaId() != null) {
            holdPhoto(sender, d.mediaId());
        }
        if (d.postId() != null && community.postCards(List.of(d.postId()), sender).isEmpty()) {
            throw new ApiException(ErrorCode.CHAT_SHARE_ITEM_NOT_FOUND);
        }
        if (d.placeId() == null) {
            return SentPlace.NONE;
        }
        if (tripId != null) {
            Optional<TripPlaceQueries.CustomPlace> own = tripPlaces.customPlace(tripId, d.placeId());
            if (own.isPresent()) {
                return new SentPlace(null, own.get().id(), own.get().destinationId());
            }
        }
        Place place = places.activePlace(d.placeId())
                .orElseThrow(() -> new ApiException(ErrorCode.CHAT_SHARE_ITEM_NOT_FOUND));
        if (!community.hasSavedPlace(sender, place.id())
                && !(tripId != null && tripPlaces.isInItinerary(tripId, place.id()))) {
            throw new ApiException(ErrorCode.CHAT_SHARE_NOT_ALLOWED);
        }
        return new SentPlace(place.id(), null, place.destinationId());
    }

    private void holdPhoto(UUID sender, UUID mediaId) {
        try {
            media.attach(sender, mediaId, MediaKind.CHAT_IMAGE);
        } catch (ApiException e) {
            if (e.code() == ErrorCode.MEDIA_NOT_READY) {
                IdempotencyInterceptor.doNotStoreResult();
            }
            throw e;
        }
        // Dòng ảnh đã khoá nên hai tin không giành cùng một ảnh.
        if (!messages.photosAmong(List.of(mediaId)).isEmpty()) {
            throw new ApiException(ErrorCode.MEDIA_IN_USE);
        }
    }

    /** Ghi tin vào cuộc đã khoá. */
    Row write(Locked c, UUID sender, UUID clientMessageId, Draft d, SentPlace place, Instant now) {
        Row row = new Row(UuidV7.next(), c.id(), sender, clientMessageId, c.lastSeq() + 1, c.lastSyncSeq() + 1,
                d.kind(), d.text(), d.mediaId(), place.placeId(), place.customPlaceId(),
                place.destinationId(), d.postId(), d.replyToId(), false, now);
        try {
            messages.insert(row, d.text() == null ? null : SearchText.normalize(d.text()));
        } catch (DataIntegrityViolationException e) {
            if (d.placeId() != null && e.getMostSpecificCause() instanceof SQLException sql
                    && FOREIGN_KEY_VIOLATION.equals(sql.getSQLState())) {
                // Nơi bị xoá giữa lúc kiểm và lúc ghi.
                throw new ApiException(ErrorCode.CHAT_SHARE_ITEM_NOT_FOUND);
            }
            throw e;
        }
        conversations.saveNewMessage(c.id(), row.seq(), row.syncSeq(), now);
        return row;
    }

    /**
     * Sự kiện của tin vừa {@link #write}. {@code reachable}: người đã giữ tài khoản và không chặn nhau với người gửi; ai khác
     * trong nhóm thì không được báo.
     */
    static ChatEvents.MessageCreated created(Locked c, Row written, Set<UUID> reachable) {
        Map<Boolean, List<UUID>> others = c.others().stream().collect(Collectors.partitioningBy(reachable::contains));
        return new ChatEvents.MessageCreated(c.id(), written.id(), written.seq(), written.senderId(), c.tripId(),
                others.get(true), others.get(false), written.createdAt());
    }
}
