package com.movie.ai.crypto;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 模型密钥的对称加解密。AES-256/GCM。
 *
 * <p>落库格式为 {@code enc:v1:<Base64(IV || 密文 || 认证标签)>}。带前缀的好处有两个：
 * 一是历史明文数据能被识别出来（没有前缀就按明文处理，不会解密报错），
 * 二是以后换算法可以升到 v2 而不影响老数据。
 *
 * <p>主密钥来自配置项 {@code app.crypto.key}，生产环境应通过环境变量 CRYPTO_KEY 注入。
 * 主密钥本身不落库，只做一次 SHA-256 派生成 32 字节的 AES 密钥。
 */
@Slf4j
@Component
public class SecretCipher {

    /** 密文前缀，同时充当版本号 */
    public static final String PREFIX = "enc:v1:";

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final String FALLBACK_KEY = "movie-ai-default-key-change-me";

    /** MyBatis 的 TypeHandler 由框架直接 new，拿不到 Spring 容器，用静态引用回指 */
    private static volatile SecretCipher instance;

    private final SecretKeySpec keySpec;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${app.crypto.key:}") String masterKey) {
        String material = masterKey;
        if (material == null || material.isBlank()) {
            material = FALLBACK_KEY;
            log.warn("未配置 app.crypto.key，模型密钥将用内置默认主密钥加密；生产环境请注入环境变量 CRYPTO_KEY");
        }
        this.keySpec = new SecretKeySpec(sha256(material), "AES");
        instance = this;
        log.info("模型密钥加密已启用（AES-256/GCM，前缀 {}）", PREFIX);
    }

    static SecretCipher get() {
        SecretCipher cipher = instance;
        if (cipher == null) {
            throw new IllegalStateException("SecretCipher 尚未初始化");
        }
        return cipher;
    }

    /** 是否已是密文 */
    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    /**
     * 加密。空值原样返回，避免把 null 写成 "enc:v1:..."。
     * 已经是密文的直接返回，重复调用是幂等的。
     */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty() || isEncrypted(plain)) {
            return plain;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));

            byte[] packed = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, packed, 0, iv.length);
            System.arraycopy(encrypted, 0, packed, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(packed);
        } catch (Exception e) {
            throw new IllegalStateException("密钥加密失败", e);
        }
    }

    /**
     * 解密。没有前缀的按历史明文原样返回，保证老数据在迁移前也能用。
     * 解密失败返回空串并告警，比把密文当密钥发出去更容易排查。
     */
    public String decrypt(String stored) {
        if (stored == null || stored.isEmpty() || !isEncrypted(stored)) {
            return stored;
        }
        try {
            byte[] packed = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (packed.length <= IV_BYTES) {
                log.warn("密钥密文长度异常，按未配置处理");
                return "";
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec,
                    new GCMParameterSpec(TAG_BITS, packed, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(packed, IV_BYTES, packed.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("密钥解密失败，可能是主密钥变更：{}", e.getMessage());
            return "";
        }
    }

    private static byte[] sha256(String material) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(material.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
