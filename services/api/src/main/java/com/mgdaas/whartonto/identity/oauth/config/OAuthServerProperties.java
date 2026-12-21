package com.mgdaas.whartonto.identity.oauth.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 内置 OAuth2 授权服务器(WHONTO-103)配置。
 * issuer-uri:本机授权服务器 issuer,discovery/JWT iss 均以此为准;
 * web-base-uri:控制台地址,未登录跳转与 consent 页跳转的前缀。
 */
@ConfigurationProperties(prefix = "whartonto.oauth")
public class OAuthServerProperties {

    private String issuerUri = "http://localhost:8080";
    private String webBaseUri = "http://localhost:5173";

    public String getIssuerUri() {
        return issuerUri;
    }

    public void setIssuerUri(String issuerUri) {
        this.issuerUri = issuerUri;
    }

    public String getWebBaseUri() {
        return webBaseUri;
    }

    public void setWebBaseUri(String webBaseUri) {
        this.webBaseUri = webBaseUri;
    }
}
