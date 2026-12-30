package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.place.application.PlaceUsagePort;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Nơi đang ở trong tin nhắn: nạp lại dữ liệu bỏ nơi đó thì ẩn, không xoá (TASK-193). */
@Component
public class ChatPlaceUsage implements PlaceUsagePort {

    private final ChatMessageRepository messages;

    public ChatPlaceUsage(ChatMessageRepository messages) {
        this.messages = messages;
    }

    @Override
    public Set<UUID> inUse(Collection<UUID> placeIds) {
        return messages.placesAmong(placeIds);
    }
}
