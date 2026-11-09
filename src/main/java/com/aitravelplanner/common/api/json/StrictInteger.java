package com.aitravelplanner.common.api.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Chỉ nhận số nguyên JSON: chặn Jackson tự ép số thực/chuỗi thành số nguyên (mặc định {@code 29.7 → 29}, {@code "29" → 29}).
 * Sai token ⇒ {@code MismatchedInputException} ⇒ {@code 400 COMMON_BAD_REQUEST}. Dùng qua
 * {@code @JsonDeserialize(using = StrictInteger.class)} (hoặc {@code contentUsing} cho phần tử danh sách).
 */
public final class StrictInteger extends JsonDeserializer<Integer> {

    @Override
    public Integer deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
            return (Integer) ctxt.handleUnexpectedToken(Integer.class, p);
        }
        return p.getIntValue();
    }
}
