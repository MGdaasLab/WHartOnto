package com.mgdaas.whartonto.identity.api;

import java.util.List;

/**
 * identity.whoami MCP 工具返回体：当前凭证的身份自省。
 * user/systemRole/systemPermissions 来自 DB 实时读取；
 * authStrategy/scopeConstrained/tokenScopes 来自凭证本身（CurrentUser）。
 */
public record WhoamiResponse(
        UserSummary user,
        String systemRole,
        List<String> systemPermissions,
        String authStrategy,
        boolean scopeConstrained,
        List<String> tokenScopes
) {
}
