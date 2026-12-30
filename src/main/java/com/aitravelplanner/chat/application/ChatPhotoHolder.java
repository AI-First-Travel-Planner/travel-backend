package com.aitravelplanner.chat.application;

import com.aitravelplanner.chat.persistence.ChatMessageRepository;
import com.aitravelplanner.media.application.MediaHolders;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Tin nhắn giữ ảnh tới khi thu hồi (TASK-193). */
@Component
public class ChatPhotoHolder implements MediaHolders {

    private final ChatMessageRepository messages;

    public ChatPhotoHolder(ChatMessageRepository messages) {
        this.messages = messages;
    }

    @Override
    public Set<UUID> held(Collection<UUID> mediaIds) {
        return messages.photosAmong(mediaIds);
    }
}
