package com.aitravelplanner.collab.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.collab.api.dto.CollabRequests;
import com.aitravelplanner.collab.api.dto.CollabResponses;
import com.aitravelplanner.collab.application.CollabViews;
import com.aitravelplanner.collab.application.InvitationService;
import com.aitravelplanner.collab.application.JoinRequestService;
import com.aitravelplanner.collab.application.TripCollabService;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.idempotency.Idempotent;
import com.aitravelplanner.common.idempotency.IdempotentExecution;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** {@code collab-api.md} v0.1: đi cùng nhau (TASK-212). */
@RestController
public class CollabController {

    private final TripCollabService collab;
    private final InvitationService invitations;
    private final JoinRequestService joins;
    private final IdempotentExecution idempotent;

    public CollabController(TripCollabService collab, InvitationService invitations, JoinRequestService joins,
                            IdempotentExecution idempotent) {
        this.collab = collab;
        this.invitations = invitations;
        this.joins = joins;
        this.idempotent = idempotent;
    }

    @GetMapping(ApiPaths.TRIP_MEMBERS)
    public ApiResponse<CollabViews.TripMembers> members(@CurrentAccount AccountRef account,
                                                        @PathVariable String tripId) {
        return ApiResponse.ok(collab.members(account, tripId));
    }

    @PostMapping(ApiPaths.TRIP_MEMBERS)
    @Idempotent
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CollabViews.Member> addNamed(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                    @RequestBody CollabRequests.AddNamed body) {
        return idempotent.run(HttpStatus.CREATED,
                () -> ApiResponse.ok(collab.addNamed(account, tripId, body.name())));
    }

    @PatchMapping(ApiPaths.TRIP_MEMBER)
    public ApiResponse<CollabViews.Member> changeRole(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                      @PathVariable String memberId,
                                                      @RequestBody CollabRequests.ChangeRole body) {
        return ApiResponse.ok(collab.changeRole(account, tripId, memberId, body.role()));
    }

    @DeleteMapping(ApiPaths.TRIP_MEMBER)
    public ApiResponse<CollabResponses.Id> remove(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                  @PathVariable String memberId) {
        return ApiResponse.ok(new CollabResponses.Id(collab.remove(account, tripId, memberId)));
    }

    @PostMapping(ApiPaths.TRIP_LEAVE)
    public ApiResponse<CollabResponses.Left> leave(@CurrentAccount AccountRef account, @PathVariable String tripId) {
        return ApiResponse.ok(new CollabResponses.Left(collab.leave(account, tripId)));
    }

    @PostMapping(ApiPaths.TRIP_OWNERSHIP_TRANSFER)
    public ApiResponse<CollabViews.TripMembers> transfer(@CurrentAccount AccountRef account,
                                                         @PathVariable String tripId,
                                                         @RequestBody CollabRequests.Transfer body) {
        return ApiResponse.ok(collab.transfer(account, tripId, body.memberId()));
    }

    @PostMapping(ApiPaths.TRIP_TRIP_INVITATIONS)
    @Idempotent
    public ResponseEntity<ApiResponse<CollabViews.Invitation>> invite(@CurrentAccount AccountRef account,
                                                                      @PathVariable String tripId,
                                                                      @RequestBody CollabRequests.Invite body) {
        return idempotent.runEntity(() -> saved(invitations.invite(account, tripId, body.accountId(),
                body.username(), body.role())));
    }

    @DeleteMapping(ApiPaths.TRIP_TRIP_INVITATION)
    public ApiResponse<CollabResponses.Id> withdrawInvitation(@CurrentAccount AccountRef account,
                                                              @PathVariable String tripId,
                                                              @PathVariable String invitationId) {
        return ApiResponse.ok(new CollabResponses.Id(invitations.withdraw(account, tripId, invitationId)));
    }

    @PostMapping(ApiPaths.TRIP_JOIN_CODE)
    public ApiResponse<CollabViews.JoinCode> code(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                  @RequestBody(required = false) CollabRequests.GetCode body) {
        return ApiResponse.ok(joins.code(account, tripId, body != null && Boolean.TRUE.equals(body.renew())));
    }

    @PostMapping(ApiPaths.TRIP_JOIN_REQUEST_APPROVE)
    public ApiResponse<CollabViews.Member> approve(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                   @PathVariable String requestId,
                                                   @RequestBody(required = false) CollabRequests.Approve body) {
        return ApiResponse.ok(joins.approve(account, tripId, requestId, body == null ? null : body.role()));
    }

    @PostMapping(ApiPaths.TRIP_JOIN_REQUEST_REJECT)
    public ApiResponse<CollabResponses.Id> reject(@CurrentAccount AccountRef account, @PathVariable String tripId,
                                                  @PathVariable String requestId) {
        return ApiResponse.ok(new CollabResponses.Id(joins.reject(account, tripId, requestId)));
    }

    @GetMapping(ApiPaths.TRIP_INVITATIONS)
    public ApiResponse<List<CollabViews.MyInvitation>> myInvitations(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return page(invitations.mine(account, limit, offset));
    }

    @PostMapping(ApiPaths.TRIP_INVITATION_ACCEPT)
    public ApiResponse<InvitationService.Accepted> accept(@CurrentAccount AccountRef account,
                                                          @PathVariable String invitationId) {
        return ApiResponse.ok(invitations.accept(account, invitationId));
    }

    @PostMapping(ApiPaths.TRIP_INVITATION_DECLINE)
    public ApiResponse<CollabResponses.Id> decline(@CurrentAccount AccountRef account,
                                                   @PathVariable String invitationId) {
        return ApiResponse.ok(new CollabResponses.Id(invitations.decline(account, invitationId)));
    }

    @PostMapping(ApiPaths.TRIP_JOIN_REQUESTS)
    @Idempotent
    public ResponseEntity<ApiResponse<CollabViews.MyJoinRequest>> join(@CurrentAccount AccountRef account,
                                                                       @RequestBody CollabRequests.Join body) {
        joins.countAttempt(account); // giao dịch riêng: lần nhập sai cũng phải được đếm
        return idempotent.runEntity(() -> saved(joins.request(account, body.code())));
    }

    @GetMapping(ApiPaths.TRIP_JOIN_REQUESTS)
    public ApiResponse<List<CollabViews.MyJoinRequest>> myRequests(
            @CurrentAccount AccountRef account,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return page(joins.mine(account, limit, offset));
    }

    @DeleteMapping(ApiPaths.TRIP_JOIN_REQUEST)
    public ApiResponse<CollabResponses.Id> withdrawRequest(@CurrentAccount AccountRef account,
                                                           @PathVariable String requestId) {
        return ApiResponse.ok(new CollabResponses.Id(joins.withdraw(account, requestId)));
    }

    private static <T> ResponseEntity<ApiResponse<T>> saved(CollabViews.Saved<T> s) {
        return ResponseEntity.status(s.created() ? HttpStatus.CREATED : HttpStatus.OK).body(ApiResponse.ok(s.value()));
    }

    private static <T> ApiResponse<List<T>> page(CollabViews.Page<T> p) {
        return ApiResponse.page(p.items(), new ApiResponse.Pagination(p.limit(), p.offset(), p.total()));
    }
}
