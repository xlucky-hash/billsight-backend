package com.ldj.utlis;

import com.ldj.config.EncryptProperties;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 账单敏感字段加密工具（AES-256-GCM）+ 商户名盲索引（HMAC-SHA256）。
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li><b>加密</b>：AES/GCM/NoPadding，每次加密生成随机 12 字节 IV，
 *       密文自带认证标签（防篡改），输出 {@code Base64(iv ‖ ciphertext ‖ tag)}。</li>
 *   <li><b>盲索引</b>：{@code HMAC-SHA256(blindKey, 原文)} 的十六进制摘要，
 *       用于「完整商户名等值匹配」。带密钥的 HMAC 无法反向枚举明文，
 *       因此不能替代 LIKE 模糊搜索——模糊搜索在加密前提下天然不可行，
 *       本工具只保证「精确商户名」可查。</li>
 *   <li><b>密钥隔离</b>：AES 密钥与盲索引密钥分离，且都从环境变量注入。</li>
 * </ul>
 *
 * <p>注意：本类为静态工具，密钥由调用方传入（来自 {@link EncryptProperties}），
 * 不自行持有 Spring Bean，避免与 MyBatis TypeHandler 的实例化时机耦合。</p>
 */
public final class AesGcmEncryptor {

    /** AES-GCM 推荐 IV 长度：96 bit（12 字节） */
    private static final int IV_LENGTH = 12;

    /** GCM 认证标签长度：128 bit */
    private static final int TAG_BITS = 128;

    /** 用于生成随机 IV 的 CSPRNG */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private AesGcmEncryptor() {
        // 工具类禁止实例化
    }

    // ==================== 加解密 ====================

    /**
     * AES-256-GCM 加密。
     *
     * @param plaintext 明文（不能为 null 或空）
     * @param key       密钥（Base64 编码的 32 字节；若传入原始字符串会被 SHA-256 规整为 32 字节）
     * @return Base64(iv + ciphertext + tag)
     */
    public static String encrypt(String plaintext, String key) {
        if (plaintext == null || plaintext.isEmpty()) {
            return plaintext;
        }
        try {
            byte[] keyBytes = normalizeKey(key);
            byte[] iv = new byte[IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));

            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            // 组装 iv + ciphertext（ciphertext 已含 tag）
            byte[] out = new byte[IV_LENGTH + ciphertext.length];
            System.arraycopy(iv, 0, out, 0, IV_LENGTH);
            System.arraycopy(ciphertext, 0, out, IV_LENGTH, ciphertext.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) {
            throw new IllegalStateException("AES-GCM 加密失败", e);
        }
    }

    /**
     * AES-256-GCM 解密。
     *
     * @param ciphertext Base64(iv + ciphertext + tag)，由 {@link #encrypt} 生成
     * @param key        加密时使用的同一密钥
     * @return 明文
     */
    public static String decrypt(String ciphertext, String key) {
        if (ciphertext == null || ciphertext.isEmpty()) {
            return ciphertext;
        }
        try {
            byte[] keyBytes = normalizeKey(key);
            byte[] data = Base64.getDecoder().decode(ciphertext);
            if (data.length < IV_LENGTH + 16) {
                throw new IllegalArgumentException("密文长度非法，可能为未加密的存量明文");
            }

            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(data, 0, iv, 0, IV_LENGTH);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(keyBytes, "AES"),
                    new GCMParameterSpec(TAG_BITS, iv));

            byte[] plaintext = cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (Exception e) {
            // 解密失败（密钥错误/数据被篡改/存量明文）时，宁可抛异常暴露问题，也不静默返回乱码
            throw new IllegalStateException("AES-GCM 解密失败：密钥不匹配或数据已损坏", e);
        }
    }

    // ==================== HMAC 盲索引 ====================

    /**
     * 商户名盲索引：{@code HMAC-SHA256(blindKey, 原文)} 十六进制摘要。
     * 用于「完整商户名」等值匹配，替代加密后无法执行的 LIKE 模糊搜索。
     *
     * @param plaintext 商户名原文
     * @param blindKey  盲索引密钥（独立于 AES 密钥）
     * @return 64 位十六进制小写字符串；原文为空时返回 null
     */
    public static String blindIndex(String plaintext, String blindKey) {
        if (plaintext == null || plaintext.isEmpty()) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(blindKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hash = mac.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            return toHex(hash);
        } catch (Exception e) {
            throw new IllegalStateException("计算商户名 HMAC 盲索引失败", e);
        }
    }

    // ==================== 内部工具 ====================

    /**
     * 把密钥规整为 32 字节（AES-256 要求）。
     * <ul>
     *   <li>若 key 是合法的 Base64 且解码后正好 32 字节，则直接使用；</li>
     *   <li>否则对原始字符串做 SHA-256 取 32 字节摘要作为密钥。
     *       这样即使用户只填了一句口令，也能安全地派生出一把固定长度的密钥。</li>
     * </ul>
     */
    private static byte[] normalizeKey(String key) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("加密密钥不能为空，请通过环境变量 FINANCE_ENC_KEY 注入");
        }
        // 尝试按 Base64 解码；只有恰好 32 字节才视为「标准 AES-256 密钥」
        try {
            byte[] decoded = Base64.getDecoder().decode(key);
            if (decoded.length == 32) {
                return decoded;
            }
        } catch (IllegalArgumentException ignored) {
            // 不是合法 Base64，走 SHA-256 派生
        }
        // 口令模式：SHA-256 派生 32 字节
        return sha256(key.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
