package com.mgdaas.whartonto.integration.secret;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.integration.config.DataSourceSecretProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Component
public class DataSourceSecretCipher {
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String ALGORITHM = "AES-256-GCM";
    private static final int ENVELOPE_VERSION = 1;
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final DataSourceSecretProperties properties;
    private final ObjectMapper objectMapper;
    private final SecureRandom secureRandom;

    @Autowired
    public DataSourceSecretCipher(DataSourceSecretProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, new SecureRandom());
    }

    DataSourceSecretCipher(
            DataSourceSecretProperties properties,
            ObjectMapper objectMapper,
            SecureRandom secureRandom
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.secureRandom = secureRandom;
    }

    public String encrypt(UUID projectId, UUID dataSourceId, String secretKey, String plaintext) {
        byte[] iv = new byte[IV_BYTES];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, masterKey(), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData(projectId, dataSourceId, secretKey));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return objectMapper.writeValueAsString(new SecretEnvelope(
                    ENVELOPE_VERSION,
                    ALGORITHM,
                    Base64.getEncoder().encodeToString(iv),
                    Base64.getEncoder().encodeToString(ciphertext)
            ));
        } catch (AppException exception) {
            throw exception;
        } catch (GeneralSecurityException | JsonProcessingException exception) {
            throw new AppException(
                    "DATA_SOURCE_SECRET_ENCRYPTION_FAILED",
                    "Data source secret encryption failed"
            );
        }
    }

    public String decrypt(UUID projectId, UUID dataSourceId, String secretKey, String envelopeJson) {
        SecretEnvelope envelope = parseEnvelope(envelopeJson);
        if (envelope.version() != ENVELOPE_VERSION || !ALGORITHM.equals(envelope.algorithm())) {
            throw new AppException(
                    "DATA_SOURCE_SECRET_FORMAT_UNSUPPORTED",
                    "Data source secret format is unsupported"
            );
        }
        try {
            byte[] iv = Base64.getDecoder().decode(envelope.iv());
            byte[] ciphertext = Base64.getDecoder().decode(envelope.ciphertext());
            if (iv.length != IV_BYTES) {
                throw new IllegalArgumentException("Invalid IV length");
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, masterKey(), new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(associatedData(projectId, dataSourceId, secretKey));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (AppException exception) {
            throw exception;
        } catch (AEADBadTagException exception) {
            throw decryptionFailed();
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw decryptionFailed();
        }
    }

    private SecretEnvelope parseEnvelope(String envelopeJson) {
        try {
            return objectMapper.readValue(envelopeJson, SecretEnvelope.class);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw decryptionFailed();
        }
    }

    private SecretKeySpec masterKey() {
        String configured = properties.getMasterKey();
        try {
            byte[] key = configured == null ? new byte[0] : Base64.getDecoder().decode(configured.trim());
            if (key.length != KEY_BYTES) {
                throw new IllegalArgumentException("Invalid key length");
            }
            return new SecretKeySpec(key, "AES");
        } catch (IllegalArgumentException exception) {
            throw new AppException(
                    "DATA_SOURCE_SECRET_KEY_INVALID",
                    "Data source secret key is invalid"
            );
        }
    }

    private byte[] associatedData(UUID projectId, UUID dataSourceId, String secretKey) {
        return (projectId + ":" + dataSourceId + ":" + secretKey).getBytes(StandardCharsets.UTF_8);
    }

    private AppException decryptionFailed() {
        return new AppException(
                "DATA_SOURCE_SECRET_DECRYPTION_FAILED",
                "Data source secret decryption failed"
        );
    }

    private record SecretEnvelope(int version, String algorithm, String iv, String ciphertext) {
    }
}
