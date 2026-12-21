package com.mgdaas.whartonto.identity.oauth.service;

import com.mgdaas.whartonto.identity.mapper.OAuthSigningKeyMapper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * 内置授权服务器 JWT 签名密钥(WHONTO-103):
 * 首次启动生成 RSA-2048 并写入 oauth_signing_key,之后从库加载,
 * 保证重启/多实例下 access token 均可用同一公钥验签。
 */
@Service
public class OAuthSigningKeyService {

    public static final String KEY_ID = "rsa-1";
    public static final String JWK_KEY_ID = "whartonto-oauth-1";

    private final OAuthSigningKeyMapper mapper;

    private RSAPublicKey publicKey;
    private RSAPrivateKey privateKey;

    public OAuthSigningKeyService(OAuthSigningKeyMapper mapper) {
        this.mapper = mapper;
        reload();
    }

    /** 从库加载密钥;不存在则生成并持久化(供测试模拟重启调用)。 */
    public synchronized void reload() {
        var storedPublic = mapper.findPublicKeyPemById(KEY_ID);
        var storedPrivate = mapper.findPrivateKeyPemById(KEY_ID);
        if (storedPublic.isPresent() && storedPrivate.isPresent()) {
            this.publicKey = readPublicPem(storedPublic.get());
            this.privateKey = readPrivatePem(storedPrivate.get());
            return;
        }
        KeyPair pair = generateRsaKeyPair();
        mapper.insert(KEY_ID, "RSA", toPem(pair.getPublic().getEncoded()), toPem(pair.getPrivate().getEncoded()));
        this.publicKey = (RSAPublicKey) pair.getPublic();
        this.privateKey = (RSAPrivateKey) pair.getPrivate();
    }

    public RSAPublicKey publicKey() {
        return publicKey;
    }

    public RSAPrivateKey privateKey() {
        return privateKey;
    }

    public String keyId() {
        return JWK_KEY_ID;
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("RSA unavailable", exception);
        }
    }

    private static String toPem(byte[] encoded) {
        return "-----BEGIN KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(encoded)
                + "\n-----END KEY-----\n";
    }

    private static RSAPublicKey readPublicPem(String pem) {
        try {
            byte[] decoded = decodePem(pem);
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(decoded));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException exception) {
            throw new IllegalStateException("Stored OAuth signing public key is invalid", exception);
        }
    }

    private static RSAPrivateKey readPrivatePem(String pem) {
        try {
            byte[] decoded = decodePem(pem);
            return (RSAPrivateKey) KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(decoded));
        } catch (NoSuchAlgorithmException | InvalidKeySpecException exception) {
            throw new IllegalStateException("Stored OAuth signing private key is invalid", exception);
        }
    }

    private static byte[] decodePem(String pem) {
        String base64 = pem.replaceAll("-----(BEGIN|END) KEY-----", "").replaceAll("\\s", "");
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException exception) {
            throw new UncheckedIOException(new IOException("Invalid PEM payload", exception));
        }
    }
}
