package com.aitravelplanner.trip.api.dto;

import com.aitravelplanner.trip.application.TripValidator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.io.IOException;
import java.util.List;

/**
 * Body {@code POST /trip/trips} — {@code TripInput} ({@code trip-api.md} §3.2). Ngày, giờ, enum, id nhận dạng chuỗi
 * để bộ kiểm báo lỗi tại trường. Sai kiểu JSON ⇒ {@code 400} (TASK-005 §6): số nguyên chỉ nhận số nguyên JSON
 * ({@code 10.5}, {@code "abc"} bị từ chối), trường chuỗi chỉ nhận chuỗi JSON ({@code 20261201}, {@code [1]} bị từ chối).
 */
public record TripRequest(@JsonDeserialize(contentUsing = StrictString.class) List<String> destinationIds,
                          @JsonDeserialize(using = StrictString.class) String startDate,
                          @JsonDeserialize(using = StrictString.class) String endDate,
                          @JsonDeserialize(using = StrictLong.class) Long budgetVnd,
                          @JsonDeserialize(using = StrictString.class) String departureTime,
                          @JsonDeserialize(using = StrictString.class) String returnTime,
                          @JsonDeserialize(using = StrictInteger.class) Integer travelerCount,
                          @JsonDeserialize(contentUsing = StrictString.class) List<String> interests,
                          @JsonDeserialize(using = StrictString.class) String preferredTransport,
                          @JsonDeserialize(using = StrictString.class) String intercityTransport) {

    public TripValidator.Input toInput() {
        return new TripValidator.Input(destinationIds, startDate, endDate, budgetVnd, departureTime, returnTime,
                travelerCount, interests, preferredTransport, intercityTransport);
    }

    @Override
    public String toString() {
        return "TripRequest[]";
    }

    /** Chặn Jackson tự ép số thực/chuỗi thành số nguyên (mặc định {@code 10.5 → 10}). */
    static final class StrictLong extends JsonDeserializer<Long> {
        @Override
        public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Long) ctxt.handleUnexpectedToken(Long.class, p);
            }
            return p.getLongValue();
        }
    }

    /** Chặn Jackson tự ép số/boolean thành chuỗi (mặc định {@code 20261201 → "20261201"}). */
    static final class StrictString extends JsonDeserializer<String> {
        @Override
        public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_STRING) {
                return (String) ctxt.handleUnexpectedToken(String.class, p);
            }
            return p.getText();
        }
    }

    static final class StrictInteger extends JsonDeserializer<Integer> {
        @Override
        public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
            }
            return p.getIntValue();
        }
    }
}
