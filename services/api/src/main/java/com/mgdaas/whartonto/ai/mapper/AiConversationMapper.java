package com.mgdaas.whartonto.ai.mapper;

import com.mgdaas.whartonto.ai.model.AiConversation;
import com.mgdaas.whartonto.ai.model.AiMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface AiConversationMapper {
    void insertConversation(AiConversation conversation);
    List<AiConversation> findConversations(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId);
    Optional<AiConversation> findConversation(
            @Param("id") UUID id,
            @Param("projectId") UUID projectId,
            @Param("branchId") UUID branchId
    );
    Optional<AiConversation> findConversationByProject(
            @Param("id") UUID id,
            @Param("projectId") UUID projectId
    );
    Optional<AiConversation> findLatestConversation(@Param("projectId") UUID projectId, @Param("branchId") UUID branchId);
    int renameConversation(@Param("id") UUID id, @Param("projectId") UUID projectId, @Param("title") String title);
    int softDeleteConversation(@Param("id") UUID id, @Param("projectId") UUID projectId);
    int touchConversation(@Param("id") UUID id);
    void insertMessage(AiMessage message);
    List<AiMessage> findMessages(@Param("conversationId") UUID conversationId);
}
