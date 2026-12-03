package com.aitravelplanner.itinerary.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** API-30. {@code weatherData} do client gửi — máy chủ không gọi API thời tiết. */
public record WeatherAdaptationRequest(
        @NotNull UUID itineraryId,
        @NotNull @Valid WeatherData weatherData,
        LocalDate requestedDate
) {
    public record WeatherData(OffsetDateTime observedAt, @NotBlank @Size(max = 50) String condition,
                              Double temperatureC) {
    }
}
