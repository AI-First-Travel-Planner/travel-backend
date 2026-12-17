package com.aitravelplanner.community.api.dto;

import com.aitravelplanner.common.api.json.StrictString;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

/**
 * Body {@code PUT /community/trips/{tripId}/share} ({@code community-api.md} §2.5). Sai kiểu JSON ⇒ {@code 400}.
 * Phân biệt {@code caption} vắng (giữ) với {@code caption: null} (xoá).
 */
public class TripShareRequest {

    private String level;
    private Boolean showDates;
    private Boolean showCost;
    private String caption;
    private boolean captionPresent;

    public String getLevel() {
        return level;
    }

    @JsonDeserialize(using = StrictString.class)
    public void setLevel(String level) {
        this.level = level;
    }

    public Boolean getShowDates() {
        return showDates;
    }

    public void setShowDates(Boolean showDates) {
        this.showDates = showDates;
    }

    public Boolean getShowCost() {
        return showCost;
    }

    public void setShowCost(Boolean showCost) {
        this.showCost = showCost;
    }

    public String getCaption() {
        return caption;
    }

    @JsonSetter("caption")
    @JsonDeserialize(using = StrictString.class)
    public void setCaption(String caption) {
        this.caption = caption;
        this.captionPresent = true;
    }

    public boolean captionPresent() {
        return captionPresent;
    }
}
