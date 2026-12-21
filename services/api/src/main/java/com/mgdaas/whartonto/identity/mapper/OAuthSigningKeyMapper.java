package com.mgdaas.whartonto.identity.mapper;

import org.apache.ibatis.annotations.Param;

import java.util.Optional;

/** 内置授权服务器 JWT 签名密钥持久化(WHONTO-103)。 */
public interface OAuthSigningKeyMapper {

    Optional<String> findPublicKeyPemById(@Param("id") String id);

    Optional<String> findPrivateKeyPemById(@Param("id") String id);

    int insert(@Param("id") String id,
               @Param("algorithm") String algorithm,
               @Param("publicKeyPem") String publicKeyPem,
               @Param("privateKeyPem") String privateKeyPem);
}
