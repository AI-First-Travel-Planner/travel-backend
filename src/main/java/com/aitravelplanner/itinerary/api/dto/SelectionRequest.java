package com.aitravelplanner.itinerary.api.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Body {@code POST …/itinerary/selection} ({@code itinerary-api.md} §2.6). Thiếu field / không phải UUID ⇒ {@code 422}. */
public record SelectionRequest(@NotNull UUID jobId, @NotNull UUID optionId) {
}
