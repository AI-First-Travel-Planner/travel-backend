package com.aitravelplanner.common.api.json;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;

import java.io.IOException;

/**
 * Chỉ nhận {@code true}, {@code false} JSON: chặn Jackson tự ép chuỗi, số thành boolean. Sai token ⇒ {@code 400
 * COMMON_BAD_REQUEST}, như {@link StrictInteger}.
 */
public final class StrictBoolean extends JsonDeserializer<Boolean> {

    @Override
    public Boolean deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
        if (p.currentToken() != JsonToken.VALUE_TRUE && p.currentToken() != JsonToken.VALUE_FALSE) {
            return (Boolean) ctxt.handleUnexpectedToken(Boolean.class, p);
        }
        return p.getBooleanValue();
    }
}
