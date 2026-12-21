package com.mgdaas.whartonto.mcp;

import com.mgdaas.whartonto.identity.oauth.config.OAuthServerProperties;
import com.mgdaas.whartonto.identity.oauth.service.OAuthScopeCatalog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * RFC 9728 OAuth 2.0 Protected Resource Metadata:MCP 客户端据此发现授权服务器。
 * WHONTO-103 起授权服务器为本机内置服务(issuer 指向自身),不再依赖外部授权服务。
 * 无 Bearer 令牌访问 /mcp 时也返回 401 + WWW-Authenticate 指向本端点(见 McpBearerAuthFilter)。
 */
@RestController
public class McpProtectedResourceMetadataController {

    private final OAuthServerProperties oauthServerProperties;
    private final String resourceBaseUri;

    public McpProtectedResourceMetadataController(
            OAuthServerProperties oauthServerProperties,
            @Value("${whartonto.mcp.resource-base-uri:http://localhost:8080}") String resourceBaseUri) {
        this.oauthServerProperties = oauthServerProperties;
        this.resourceBaseUri = resourceBaseUri;
    }

    @GetMapping("/.well-known/oauth-protected-resource")
    public ResponseEntity<Map<String, Object>> metadata() {
        List<String> scopes = new ArrayList<>(OAuthScopeCatalog.names());
        return ResponseEntity.ok(Map.of(
                "resource", trimTrailingSlash(resourceBaseUri) + "/mcp",
                "authorization_servers", List.of(oauthServerProperties.getIssuerUri()),
                "scopes_supported", scopes,
                "resource_documentation", trimTrailingSlash(resourceBaseUri) + "/swagger-ui.html",
                "mcp-endpoint", trimTrailingSlash(resourceBaseUri) + "/mcp"
        ));
    }

    private static String trimTrailingSlash(String value) {
        return value == null ? "" : value.replaceAll("/$", "");
    }
}
