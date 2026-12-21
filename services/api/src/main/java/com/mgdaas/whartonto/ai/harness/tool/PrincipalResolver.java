package com.mgdaas.whartonto.ai.harness.tool;

import com.mgdaas.whartonto.identity.security.CurrentUser;

import java.util.UUID;

/**
 * 按 principalId 重建发起人身份。run 只存 principalId，approve 执行须以发起人（而非批准人）身份
 * 传播到资源层；无法重建（如用户已删除）时退回 fallback（批准人），由工具内鉴权最终裁决。
 */
@FunctionalInterface
public interface PrincipalResolver {

    CurrentUser resolve(UUID principalId, CurrentUser fallback);
}
