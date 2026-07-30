package com.ecommerce.demo.agent.reasoning;

import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Repository;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Repository
public class RedisChatMemoryRepository implements ChatMemoryRepository {

    private final RedisTemplate<String, Object> redisTemplate;
    private static final String PREFIX = "chat_memory_v3:";
    private static final long TTL_HOURS = 24;

    public RedisChatMemoryRepository(RedisTemplate<String, Object> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public static class MessageDto implements Serializable {
        public String type;
        public String text;

        public MessageDto() {}
        public MessageDto(String type, String text) {
            this.type = type;
            this.text = text;
        }
    }

    @Override
    public List<String> findConversationIds() {
        Set<String> keys = redisTemplate.keys(PREFIX + "*");
        if (keys == null) {
            return new ArrayList<>();
        }
        return keys.stream()
                .map(key -> key.replace(PREFIX, ""))
                .collect(Collectors.toList());
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        String key = PREFIX + conversationId;
        Object result = redisTemplate.opsForValue().get(key);
        List<Message> messages = new ArrayList<>();
        if (result instanceof List) {
            List<MessageDto> dtos = (List<MessageDto>) result;
            for (MessageDto dto : dtos) {
                if ("USER".equals(dto.type)) {
                    messages.add(new UserMessage(dto.text));
                } else if ("ASSISTANT".equals(dto.type)) {
                    messages.add(new AssistantMessage(dto.text));
                } else if ("SYSTEM".equals(dto.type)) {
                    messages.add(new SystemMessage(dto.text));
                }
            }
        }
        return messages;
    }

    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        String key = PREFIX + conversationId;
        
        // Fetch existing DTOs
        Object result = redisTemplate.opsForValue().get(key);
        List<MessageDto> dtos = new ArrayList<>();
        if (result instanceof List) {
            dtos = (List<MessageDto>) result;
        }

        // Add new Messages as DTOs
        for (Message m : messages) {
            String type = "USER";
            if (m instanceof AssistantMessage) type = "ASSISTANT";
            else if (m instanceof SystemMessage) type = "SYSTEM";
            
            dtos.add(new MessageDto(type, m.getText()));
        }
        
        // Save back to Redis with a 24-hour expiration
        redisTemplate.opsForValue().set(key, dtos, TTL_HOURS, TimeUnit.HOURS);
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        String key = PREFIX + conversationId;
        redisTemplate.delete(key);
    }
}
