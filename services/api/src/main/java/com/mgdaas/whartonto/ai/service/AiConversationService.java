package com.mgdaas.whartonto.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.mapper.AiConversationMapper;
import com.mgdaas.whartonto.ai.model.AiChatMessage;
import com.mgdaas.whartonto.ai.model.AiConversation;
import com.mgdaas.whartonto.ai.model.AiConversationMessageView;
import com.mgdaas.whartonto.ai.model.AiConversationSnapshot;
import com.mgdaas.whartonto.ai.model.AiConversationSummary;
import com.mgdaas.whartonto.ai.model.AiMessage;
import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.common.error.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class AiConversationService {
    private static final int MAX_TITLE_LENGTH = 50;
    private static final int MAX_HISTORY_MESSAGES = 20;
    private static final int MAX_HISTORY_CHARS = 24_000;

    private final AiConversationMapper conversationMapper;
    private final ObjectMapper objectMapper;
    private final AtomicLong messageOrder = new AtomicLong();

    public AiConversationService(AiConversationMapper conversationMapper, ObjectMapper objectMapper) {
        this.conversationMapper = conversationMapper;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AiConversation getOrCreate(UUID projectId, UUID branchId, UUID conversationId, UUID userId, String firstMessage) {
        if (conversationId != null) {
            return requireConversation(projectId, branchId, conversationId);
        }

        LocalDateTime now = LocalDateTime.now();
        AiConversation conversation = new AiConversation();
        conversation.setId(UUID.randomUUID());
        conversation.setProjectId(projectId);
        conversation.setBranchId(branchId);
        conversation.setTitle(truncateTitle(firstMessage));
        conversation.setStatus("ACTIVE");
        conversation.setCreatedBy(userId);
        conversation.setCreatedAt(now);
        conversation.setUpdatedAt(now);
        conversationMapper.insertConversation(conversation);
        return conversation;
    }

    public List<AiConversationSummary> listConversations(UUID projectId, UUID branchId) {
        return conversationMapper.findConversations(projectId, branchId).stream()
                .map(this::summary)
                .toList();
    }

    public Optional<AiConversationSnapshot> latestConversation(UUID projectId, UUID branchId) {
        return conversationMapper.findLatestConversation(projectId, branchId)
                .map(this::snapshot);
    }

    public AiConversationSnapshot getConversation(UUID projectId, UUID branchId, UUID conversationId) {
        return snapshot(requireConversation(projectId, branchId, conversationId));
    }

    @Transactional
    public AiConversationSummary renameConversation(UUID projectId, UUID conversationId, String title) {
        String normalizedTitle = title == null ? "" : title.trim();
        if (normalizedTitle.isEmpty() || normalizedTitle.length() > 200) {
            throw new AppException("AI_CONVERSATION_TITLE_INVALID", "AI conversation title must be 1 to 200 characters");
        }
        if (conversationMapper.renameConversation(conversationId, projectId, normalizedTitle) == 0) {
            throw conversationNotFound();
        }
        return summary(requireProjectConversation(projectId, conversationId));
    }

    @Transactional
    public void deleteConversation(UUID projectId, UUID conversationId) {
        if (conversationMapper.softDeleteConversation(conversationId, projectId) == 0) {
            throw conversationNotFound();
        }
    }

    @Transactional
    public void appendTurn(UUID conversationId, String userMessage, TurnResult result) {
        long order = messageOrder.getAndAdd(2);
        LocalDateTime now = LocalDateTime.now().plusNanos(order * 1_000_000);
        conversationMapper.insertMessage(message(conversationId, "user", userMessage, null, null, null, now));
        conversationMapper.insertMessage(message(
                conversationId,
                "assistant",
                result.assistantMessage(),
                toJson(result.toolEvents()),
                toJson(result.segments()),
                toJson(result.usage()),
                now.plusNanos(1_000_000)
        ));
        conversationMapper.touchConversation(conversationId);
    }

    public List<AiChatMessage> history(UUID conversationId) {
        List<AiMessage> messages = conversationMapper.findMessages(conversationId);
        List<AiChatMessage> selected = new ArrayList<>();
        int totalChars = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            AiMessage message = messages.get(i);
            int nextTotalChars = totalChars + message.getContent().length();
            if (selected.size() >= MAX_HISTORY_MESSAGES || nextTotalChars > MAX_HISTORY_CHARS) {
                break;
            }
            selected.add(new AiChatMessage(message.getRole(), message.getContent()));
            totalChars = nextTotalChars;
        }
        int omitted = messages.size() - selected.size();
        Collections.reverse(selected);
        if (omitted > 0) {
            selected.addFirst(new AiChatMessage("assistant", "(已省略较早的 " + omitted + " 条消息)"));
        }
        return selected;
    }

    private AiConversation requireConversation(UUID projectId, UUID branchId, UUID conversationId) {
        return conversationMapper.findConversation(conversationId, projectId, branchId)
                .orElseThrow(this::conversationNotFound);
    }

    private AiConversation requireProjectConversation(UUID projectId, UUID conversationId) {
        return conversationMapper.findConversationByProject(conversationId, projectId)
                .orElseThrow(this::conversationNotFound);
    }

    private AiConversationSummary summary(AiConversation conversation) {
        return new AiConversationSummary(
                conversation.getId(),
                conversation.getBranchId(),
                conversation.getTitle(),
                conversation.getCreatedAt(),
                conversation.getUpdatedAt()
        );
    }

    private AiConversationSnapshot snapshot(AiConversation conversation) {
        List<AiConversationMessageView> messages = conversationMapper.findMessages(conversation.getId()).stream()
                .map(message -> {
                    List<AiToolEvent> toolEvents = toolEvents(message);
                    return new AiConversationMessageView(
                            message.getRole(),
                            message.getContent(),
                            toolEvents,
                            segments(message, toolEvents)
                    );
                })
                .toList();
        return new AiConversationSnapshot(
                conversation.getId(),
                conversation.getTitle(),
                conversation.getUpdatedAt(),
                messages
        );
    }

    private List<AiToolEvent> toolEvents(AiMessage message) {
        String json = message.getToolEventsJson();
        if (!"assistant".equals(message.getRole()) || json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<AiToolEvent> events = objectMapper.readValue(json, new TypeReference<>() {
            });
            return events == null ? List.of() : events;
        } catch (JsonProcessingException exception) {
            return List.of();
        }
    }

    private List<AiMessageSegment> segments(AiMessage message, List<AiToolEvent> toolEvents) {
        if (!"assistant".equals(message.getRole())) {
            return List.of();
        }
        String json = message.getSegmentsJson();
        if (json != null && !json.isBlank()) {
            try {
                List<AiMessageSegment> segments = objectMapper.readValue(json, new TypeReference<>() {
                });
                if (segments != null && !segments.isEmpty()) {
                    return segments;
                }
            } catch (JsonProcessingException exception) {
                // 落到下方的合成逻辑
            }
        }
        // 旧数据没有持久化片段，按既有展示约定合成：工具事件在前、文本在后。
        List<AiMessageSegment> synthesized = new ArrayList<>();
        toolEvents.forEach(event -> synthesized.add(AiMessageSegment.tool(event)));
        String content = message.getContent();
        if (content != null && !content.isBlank()) {
            synthesized.add(AiMessageSegment.text(content));
        }
        return synthesized;
    }

    private AppException conversationNotFound() {
        return new AppException("AI_CONVERSATION_NOT_FOUND", "AI conversation not found");
    }

    private AiMessage message(
            UUID conversationId,
            String role,
            String content,
            String toolEventsJson,
            String segmentsJson,
            String usageJson,
            LocalDateTime createdAt
    ) {
        AiMessage message = new AiMessage();
        message.setId(UUID.randomUUID());
        message.setConversationId(conversationId);
        message.setRole(role);
        message.setContent(content);
        message.setToolEventsJson(toolEventsJson);
        message.setSegmentsJson(segmentsJson);
        message.setUsageJson(usageJson);
        message.setCreatedAt(createdAt);
        return message;
    }

    private String truncateTitle(String firstMessage) {
        String title = firstMessage == null ? "" : firstMessage.trim();
        if (title.length() <= MAX_TITLE_LENGTH) {
            return title;
        }
        return title.substring(0, MAX_TITLE_LENGTH);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new AppException("AI_CONVERSATION_SERIALIZATION_FAILED", "Failed to serialize AI conversation message");
        }
    }
}
