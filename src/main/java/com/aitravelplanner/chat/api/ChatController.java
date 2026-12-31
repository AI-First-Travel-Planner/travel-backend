package com.aitravelplanner.chat.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.chat.api.dto.ChatRequests;
import com.aitravelplanner.chat.api.dto.ChatResponses;
import com.aitravelplanner.chat.application.ChatSearchService;
import com.aitravelplanner.chat.application.ChatService;
import com.aitravelplanner.chat.application.ChatShareService;
import com.aitravelplanner.chat.application.TripGroupService;
import com.aitravelplanner.chat.domain.ChatMessage;
import com.aitravelplanner.chat.domain.Conversation;
import com.aitravelplanner.chat.persistence.ChatMessageRepository.Hearts;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import com.aitravelplanner.community.domain.ProfileSummary;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code chat-api.md} v0.3: nhắn riêng giữa hai người (TASK-193, TASK-194), nhóm của chuyến (TASK-214). */
@RestController
public class ChatController {

    private final ChatService service;
    private final ChatSearchService search;
    private final ChatShareService shares;
    private final TripGroupService groups;
    private final IdempotentExecution idempotent;

    public ChatController(ChatService service, ChatSearchService search, ChatShareService shares,
                          TripGroupService groups, IdempotentExecution idempotent) {
        this.service = service;
        this.search = search;
        this.shares = shares;
        this.groups = groups;
        this.idempotent = idempotent;
    }

    @GetMapping(ApiPaths.CHAT_CONVERSATIONS)
    public ApiResponse<List<Conversation>> list(@CurrentAccount AccountRef account,
                                                @RequestParam(defaultValue = "false") boolean unread,
                                                @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
                                                @RequestParam(defaultValue = "0") @Min(0) int offset) {
        ChatService.ConversationPage page = service.list(account, unread, limit, offset);
        return ApiResponse.page(page.items(), new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @PostMapping(ApiPaths.CHAT_DIRECT)
    public ResponseEntity<ApiResponse<Conversation>> open(@CurrentAccount AccountRef account,
                                                          @RequestBody ChatRequests.OpenDirect body) {
        ChatService.OpenResult result = service.open(account, body.accountId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(result.conversation()));
    }

    @PostMapping(ApiPaths.CHAT_TRIP_GROUP)
    public ResponseEntity<ApiResponse<Conversation>> openGroup(@CurrentAccount AccountRef account,
                                                               @PathVariable String tripId) {
        ChatService.OpenResult result = groups.open(account, tripId);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(ApiResponse.ok(result.conversation()));
    }

    @GetMapping(ApiPaths.CHAT_CONTACTS)
    public ApiResponse<List<ProfileSummary>> contacts(@CurrentAccount AccountRef account,
                                                      @RequestParam(required = false) String q,
                                                      @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
                                                      @RequestParam(defaultValue = "0") @Min(0) int offset) {
        ChatSearchService.ContactPage page = search.contacts(account, q, limit, offset);
        return ApiResponse.page(page.items(), new ApiResponse.Pagination(page.limit(), page.offset(), page.total()));
    }

    @GetMapping(ApiPaths.CHAT_MESSAGES)
    public ApiResponse<ChatService.History> history(@CurrentAccount AccountRef account,
                                                    @PathVariable String conversationId,
                                                    @RequestParam(required = false) @Min(0) Long before,
                                                    @RequestParam(required = false) @Min(0) Long since,
                                                    @RequestParam(defaultValue = "30") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok(service.history(account, conversationId, before, since, limit));
    }

    @PostMapping(ApiPaths.CHAT_MESSAGES)
    @Idempotent(codec = ChatMessageBodyCodec.class)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ChatMessage> send(@CurrentAccount AccountRef account, @PathVariable String conversationId,
                                         @RequestBody ChatRequests.Send b) {
        // Ghi tin, giữ ảnh và chốt Idempotency-Key trong cùng một giao dịch (BUG-003).
        return idempotent.run(HttpStatus.CREATED, () -> ApiResponse.ok(service.send(account, conversationId,
                new ChatService.SendFields(b.clientMessageId(), b.text(), b.mediaId(), b.placeId(), b.postId(),
                        b.replyToMessageId()))));
    }

    @DeleteMapping(ApiPaths.CHAT_MESSAGE)
    public ApiResponse<ChatMessage> recall(@CurrentAccount AccountRef account, @PathVariable String conversationId,
                                           @PathVariable String messageId) {
        return ApiResponse.ok(service.recall(account, conversationId, messageId));
    }

    @PutMapping(ApiPaths.CHAT_MESSAGE_HEART)
    public ApiResponse<ChatResponses.Heart> heart(@CurrentAccount AccountRef account,
                                                  @PathVariable String conversationId,
                                                  @PathVariable String messageId) {
        return heart(service.setHeart(account, conversationId, messageId, true));
    }

    @DeleteMapping(ApiPaths.CHAT_MESSAGE_HEART)
    public ApiResponse<ChatResponses.Heart> unheart(@CurrentAccount AccountRef account,
                                                    @PathVariable String conversationId,
                                                    @PathVariable String messageId) {
        return heart(service.setHeart(account, conversationId, messageId, false));
    }

    private static ApiResponse<ChatResponses.Heart> heart(Hearts h) {
        return ApiResponse.ok(new ChatResponses.Heart(h.count(), h.isMine()));
    }

    @PostMapping(ApiPaths.CHAT_READ)
    public ApiResponse<ChatResponses.Read> read(@CurrentAccount AccountRef account,
                                                @PathVariable String conversationId,
                                                @RequestBody ChatRequests.Read body) {
        return ApiResponse.ok(new ChatResponses.Read(service.markRead(account, conversationId, body.upToSeq())));
    }

    @PutMapping(ApiPaths.CHAT_MUTE)
    public ApiResponse<ChatResponses.Mute> mute(@CurrentAccount AccountRef account,
                                                @PathVariable String conversationId,
                                                @RequestBody ChatRequests.Mute body) {
        return ApiResponse.ok(new ChatResponses.Mute(service.setMuted(account, conversationId, body.isMuted())));
    }

    @GetMapping(ApiPaths.CHAT_SEARCH)
    public ApiResponse<ChatSearchService.Found> search(@CurrentAccount AccountRef account,
                                                       @RequestParam(required = false) String q,
                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit) {
        return ApiResponse.ok(search.search(account, q, limit));
    }

    @PostMapping(ApiPaths.CHAT_SHARES)
    @Idempotent
    public ApiResponse<ChatShareService.Results> share(@CurrentAccount AccountRef account,
                                                       @RequestBody ChatRequests.Share b) {
        return idempotent.run(HttpStatus.OK, () -> ApiResponse.ok(shares.share(account,
                new ChatShareService.ShareFields(b.placeId(), b.postId(), b.accountIds(), b.text()))));
    }
}
