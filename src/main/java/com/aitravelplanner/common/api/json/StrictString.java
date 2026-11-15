package com.aitravelplanner.common.api.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Chỉ nhận chuỗi JSON: chặn Jackson tự ép số/boolean thành chuỗi (mặc định {@code 1 → "1"}).
 * Sai token ⇒ {@code MismatchedInputException} ⇒ {@code 400 COMMON_BAD_REQUEST}. Dùng qua
 * {@code @JsonDeserialize(using = StrictString.class)} (hoặc {@code contentUsing} cho phần tử danh sách).
 */
public final class StrictString extends JsonDeserializer<String> {

    @Override
    public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() != JsonToken.VALUE_STRING) {
            return (String) ctxt.handleUnexpectedToken(String.class, p);
        }
        return p.getText();
    }
}
