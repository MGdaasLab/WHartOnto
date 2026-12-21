package com.mgdaas.whartonto.identity.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * REST 直连通道的 scope 门禁(与 MCP 工具 scope 语义一致,见 McpToolExecutor.hasRequiredScopes)。
 *
 * PAT 携带 scope 集合时,按请求路径域要求对应 scope;返回 null 表示放行,
 * 返回错误消息表示拒绝(由过滤器写 403 envelope——filter 层异常不经过
 * GlobalExceptionHandler,故不走抛出路径)。
 *
 * 读操作要求 <domain>:read,写操作(POST/PUT/PATCH/DELETE)要求 <domain>:write;
 * /api/v1/projects/** -> project 域;/api/v1/ontology/** -> ontology 域;
 * 其余 /api/v1 路径(如 /api/v1/me)暂不设域 scope(与 MCP 工具面一致逐步收敛)。
 */
@Component
public class RestScopeGate {

    /** 放行返回 null;拒绝返回错误消息(含缺失 scope 名,供调用方写响应)。 */
    public String deniedScope(String uri, String method, CurrentUser user) {
        if (!user.isScopeConstrained()) {
            return null;
        }
        if (!uri.startsWith("/api/v1/")) {
            return null;
        }
        String domain = domainOf(uri);
        if (domain == null) {
            return null;
        }
        String required = domain + ":" + (isWrite(method) ? "write" : "read");
        if (user.hasTokenScope(required)) {
            return null;
        }
        return "This token does not include the \"" + required + "\" scope required by " + method + " " + uri;
    }

    /** /api/v1/{domain}/... -> domain;不认识的路径返回 null 不设限。 */
    private static String domainOf(String uri) {
        String rest = uri.substring("/api/v1/".length());
        int slash = rest.indexOf('/');
        String head = slash < 0 ? rest : rest.substring(0, slash);
        return switch (head) {
            case "projects" -> "project";
            case "ontology" -> "ontology";
            default -> null;
        };
    }

    private static boolean isWrite(String method) {
        HttpMethod verb = HttpMethod.valueOf(method.toUpperCase(Locale.ROOT));
        return verb == HttpMethod.POST || verb == HttpMethod.PUT || verb == HttpMethod.PATCH || verb == HttpMethod.DELETE;
    }
}
