package com.mgdaas.whartonto.identity.oauth.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 内置授权服务器 scope 目录(WHONTO-103)。
 * 令牌的实际权限仍按授权用户身份 + 现有两层权限模型收窄,
 * scope 约束客户端可见的能力面:每个 MCP 工具声明所需 scope,
 * 执行时校验 token scope,不满足即拒绝(token 权限 ≤ 用户权限)。
 */
public final class OAuthScopeCatalog {

    public record ScopeEntry(String name, String label, String description) {
    }

    private static final Map<String, ScopeEntry> SCOPES = buildCatalog();

    private static Map<String, ScopeEntry> buildCatalog() {
        Map<String, ScopeEntry> catalog = new LinkedHashMap<>();
        catalog.put("profile", new ScopeEntry("profile", "基础资料", "读取你的用户名、显示名与邮箱"));
        catalog.put("mcp", new ScopeEntry("mcp", "MCP 工具访问", "通过 MCP 端点调用平台工具(不含它任何工具都无法调用)"));
        catalog.put("project:read", new ScopeEntry("project:read", "项目读取", "查看项目、成员与审计记录"));
        catalog.put("project:write", new ScopeEntry("project:write", "项目管理", "创建/更新项目、管理成员"));
        catalog.put("ontology:read", new ScopeEntry("ontology:read", "本体模型读取", "读取对象类型、链接类型与属性定义"));
        catalog.put("ontology:write", new ScopeEntry("ontology:write", "本体模型修改", "创建/修改对象类型、属性、链接类型与分支"));
        catalog.put("object:read", new ScopeEntry("object:read", "对象数据读取", "检索、查看与聚合对象记录"));
        catalog.put("object:write", new ScopeEntry("object:write", "对象数据写入", "创建对象集等对象数据写操作"));
        catalog.put("integration:read", new ScopeEntry("integration:read", "数据集成读取", "读取数据源与映射信息"));
        catalog.put("integration:write", new ScopeEntry("integration:write", "数据集成操作", "测试连接、探测 schema、保存映射草稿"));
        catalog.put("ai:read", new ScopeEntry("ai:read", "AI 配置读取", "读取 AI 供应商与模型配置"));
        catalog.put("action:execute", new ScopeEntry("action:execute", "动作执行", "定义/修改动作类型并执行、回滚、重试动作(可能产生外部副作用)"));
        return java.util.Collections.unmodifiableMap(catalog);
    }

    private OAuthScopeCatalog() {
    }

    public static Set<String> names() {
        return SCOPES.keySet();
    }

    public static boolean contains(String scope) {
        return SCOPES.containsKey(scope);
    }

    public static Optional<ScopeEntry> entry(String scope) {
        return Optional.ofNullable(SCOPES.get(scope));
    }

    public static String labelOf(String scope) {
        ScopeEntry entry = SCOPES.get(scope);
        return entry == null ? scope : entry.label();
    }

    public static String descriptionOf(String scope) {
        ScopeEntry entry = SCOPES.get(scope);
        return entry == null ? scope : entry.description();
    }
}
