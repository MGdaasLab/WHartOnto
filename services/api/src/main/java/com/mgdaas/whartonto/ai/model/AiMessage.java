package com.mgdaas.whartonto.ai.model;

import java.time.LocalDateTime;
import java.util.UUID;

public class AiMessage {
    private UUID id;
    private UUID conversationId;
    private String role;
    private String content;
    private String toolEventsJson;
    private String segmentsJson;
    private String usageJson;
    private LocalDateTime createdAt;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getConversationId() { return conversationId; }
    public void setConversationId(UUID conversationId) { this.conversationId = conversationId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getToolEventsJson() { return toolEventsJson; }
    public void setToolEventsJson(String toolEventsJson) { this.toolEventsJson = toolEventsJson; }
    public String getSegmentsJson() { return segmentsJson; }
    public void setSegmentsJson(String segmentsJson) { this.segmentsJson = segmentsJson; }
    public String getUsageJson() { return usageJson; }
    public void setUsageJson(String usageJson) { this.usageJson = usageJson; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
