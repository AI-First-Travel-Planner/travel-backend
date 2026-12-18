package com.aitravelplanner.community.api;

import com.aitravelplanner.account.api.CurrentAccount;
import com.aitravelplanner.account.domain.AccountRef;
import com.aitravelplanner.common.api.ApiPaths;
import com.aitravelplanner.common.api.ApiResponse;
import com.aitravelplanner.common.api.json.StrictString;
import com.aitravelplanner.community.api.dto.SavedItemResponse;
import com.aitravelplanner.community.application.SavedPlaceService;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** {@code community-api.md} v0.1.2 §2.10: lưu, bỏ lưu địa điểm. */
@RestController
public class SavedPlaceController {

    private final SavedPlaceService service;

    public SavedPlaceController(SavedPlaceService service) {
        this.service = service;
    }

    @PutMapping(ApiPaths.COMMUNITY_SAVED_PLACE)
    public ApiResponse<SavedItemResponse> save(@CurrentAccount AccountRef account, @PathVariable String placeId,
                                               @RequestBody(required = false) NoteRequest request) {
        return ApiResponse.ok(SavedItemResponse.of(service.save(account, placeId,
                request == null ? null : request.note())));
    }

    @DeleteMapping(ApiPaths.COMMUNITY_SAVED_PLACE)
    public ApiResponse<SavedItemResponse.Unsaved> unsave(@CurrentAccount AccountRef account,
                                                         @PathVariable String placeId) {
        service.unsave(account, placeId);
        return ApiResponse.ok(SavedItemResponse.Unsaved.INSTANCE);
    }

    /** Body {@code PUT}: {@code { note? }}. */
    public record NoteRequest(@JsonDeserialize(using = StrictString.class) String note) {
    }
}
