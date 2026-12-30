package com.aitravelplanner.assistant.api.dto;

import com.aitravelplanner.assistant.domain.TripDraft;
import com.aitravelplanner.common.domain.Interest;
import com.aitravelplanner.common.domain.TransportMode;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/** {@code TripDraft} ({@code assistant-api.md} §3.8); mọi field có mặt kể cả khi {@code null}. */
public record TripDraftResponse(List<Destination> destinations, String startDate, String endDate, Integer dayCount,
                                Long budgetVnd, String departureTime, String returnTime, Integer travelerCount,
                                List<Interest> interests, TransportMode preferredTransport,
                                TransportMode intercityTransport, List<String> missing,
                                @com.fasterxml.jackson.annotation.JsonProperty("isReady") boolean isReady) {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    public record Destination(UUID id, String name) {
    }

    static TripDraftResponse from(TripDraft d) {
        return d == null ? null : new TripDraftResponse(
                d.destinations().stream().map(s -> new Destination(s.id(), s.name())).toList(), text(d.startDate()),
                text(d.endDate()), d.dayCount(), d.budgetVnd(), time(d.departureTime()), time(d.returnTime()),
                d.travelerCount(), d.interests(), d.preferredTransport(), d.intercityTransport(),
                d.missing().stream().map(TripDraft.Missing::value).toList(), d.isReady());
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static String time(LocalTime value) {
        return value == null ? null : value.format(HH_MM);
    }
}
