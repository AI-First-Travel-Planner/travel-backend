package com.aitravelplanner.common.api.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Chỉ nhận số nguyên JSON: chặn Jackson tự ép số thực/chuỗi thành số nguyên (mặc định {@code 10.5 → 10}, {@code "10" → 10}).
 * Sai token ⇒ {@code MismatchedInputException} ⇒ {@code 400 COMMON_BAD_REQUEST}. Dùng qua
 * {@code @JsonDeserialize(using = StrictLong.class)} (hoặc {@code contentUsing} cho phần tử danh sách).
 */
public final class StrictLong extends JsonDeserializer<Long> {

    @Override
    public Long deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return (Long) ctxt.handleUnexpectedToken(Long.class, p);
        }
        return p.getLongValue();
    }
}
