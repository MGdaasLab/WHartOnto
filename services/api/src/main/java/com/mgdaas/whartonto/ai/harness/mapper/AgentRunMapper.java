package com.mgdaas.whartonto.ai.harness.mapper;

import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface AgentRunMapper {

    int insertRun(AgentRun run);

    AgentRun findRun(@Param("id") UUID id, @Param("projectId") UUID projectId);

    List<AgentRun> findRunsByProject(@Param("projectId") UUID projectId, @Param("limit") int limit);

    /** 同会话全部 run(创建时间升序)——会话事件聚合用。 */
    List<AgentRun> findRunsByConversation(@Param("projectId") UUID projectId, @Param("conversationId") UUID conversationId);

    int updateRunStatus(
            @Param("id") UUID id,
            @Param("projectId") UUID projectId,
            @Param("expectedStatus") String expectedStatus,
            @Param("targetStatus") String targetStatus,
            @Param("errorCode") String errorCode,
            @Param("errorMessage") String errorMessage
    );

    /** 执行器回填模型实际选择的技能（仅 skill_key 为 NULL 时调用，不覆盖显式指定）。 */
    int updateRunSkillKey(
            @Param("id") UUID id,
            @Param("projectId") UUID projectId,
            @Param("skillKey") String skillKey
    );

    long nextEventSequence(@Param("runId") UUID runId);

    int insertEvent(AgentRunEvent event);

    List<AgentRunEvent> findEvents(
            @Param("runId") UUID runId,
            @Param("projectId") UUID projectId,
            @Param("afterSequence") long afterSequence
    );

    int insertInvocation(AgentInvocation invocation);

    AgentInvocation findInvocation(@Param("id") UUID id, @Param("projectId") UUID projectId);

    List<AgentInvocation> findInvocationsByRun(@Param("runId") UUID runId, @Param("projectId") UUID projectId);

    int claimInvocation(
            @Param("id") UUID id,
            @Param("expectedStatus") String expectedStatus,
            @Param("targetStatus") String targetStatus,
            @Param("approvedBy") UUID approvedBy
    );

    int updateInvocationResult(
            @Param("id") UUID id,
            @Param("status") String status,
            @Param("resultJson") String resultJson,
            @Param("errorCode") String errorCode
    );
}
