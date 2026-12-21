package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 把官方 SDK 的 Streamable HTTP 传输注册为独立 Servlet。
 * Spring Security 过滤器链对注册 Servlet 同样生效(boot 的 SecurityFilterChain 默认拦 /mcp),
 * McpBearerAuthFilter 在链内完成 PAT 认证。
 */
@Configuration
public class McpServletRegistration {

    @Bean
    public ServletRegistrationBean<HttpServletStreamableServerTransportProvider> streamableMcpServlet(
            HttpServletStreamableServerTransportProvider transportProvider) {
        ServletRegistrationBean<HttpServletStreamableServerTransportProvider> registration =
                new ServletRegistrationBean<>(transportProvider, "/mcp");
        registration.setName("mcp-streamable-http");
        return registration;
    }

    @Bean
    public org.springframework.boot.web.servlet.FilterRegistrationBean<McpCatalogFilter> mcpCatalogFilter(
            McpToolCatalog catalog,
            ObjectMapper objectMapper) {
        org.springframework.boot.web.servlet.FilterRegistrationBean<McpCatalogFilter> registration =
                new org.springframework.boot.web.servlet.FilterRegistrationBean<>(
                        new McpCatalogFilter(objectMapper, catalog.tools()));
        registration.addUrlPatterns("/mcp");
        registration.setOrder(1);
        registration.setName("mcp-catalog-stateless");
        return registration;
    }

    @Bean
    public McpAuditRecorder mcpAuditRecorder(AuditEventService auditEventService, ObjectMapper objectMapper) {
        return new McpAuditRecorder(auditEventService, objectMapper);
    }

    @Bean
    public org.springframework.web.client.RestOperations oauthProxyRestOperations() {
        org.springframework.http.client.SimpleClientHttpRequestFactory factory =
                new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5_000);
        factory.setReadTimeout(30_000);
        return new org.springframework.web.client.RestTemplate(factory);
    }
}
