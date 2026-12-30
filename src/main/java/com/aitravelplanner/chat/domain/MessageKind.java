package com.aitravelplanner.chat.domain;

import java.util.Locale;

/** {@code chat-api.md} v0.1 §3.2 {@code kind}. */
public enum MessageKind {
    TEXT, IMAGE, PLACE, POST;

    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static MessageKind fromValue(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
