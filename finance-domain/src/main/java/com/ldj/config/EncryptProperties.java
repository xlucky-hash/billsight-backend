package com.ldj.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 账单敏感字段加密配置。
 *
 * <p>密钥全部通过环境变量注入，代码中不出现任何明文密钥：</p>
 * <ul>
 *   <li>{@code FINANCE_ENC_KEY}：AES-256-GCM 对称密钥（商户名等敏感字段加密）</li>
 *   <li>{@code FINANCE_BLIND_KEY}：HMAC-SHA256 盲索引密钥（商户名等值匹配，防反向枚举）</li>
 * </ul>
 *
 * <p>未配置时使用兜底默认值，仅用于本地开发；生产环境必须注入，否则安全形同虚设。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "finance.enc")
public class EncryptProperties {

    /**
     * AES-256-GCM 密钥（Base64 编码的 32 字节，或任意口令——内部用 SHA-256 派生），
     * 通过环境变量 FINANCE_ENC_KEY 注入。
     */
    private String key = "REPLACE_ME_WITH_32_BYTE_BASE64_KEY";

    /**
     * HMAC-SHA256 盲索引密钥（任意字符串，越长越好），
     * 通过环境变量 FINANCE_BLIND_KEY 注入。
     * 必须与 AES 密钥分离：一旦两者相同，攻击者拿到盲索引后更容易枚举。
     */
    private String blindKey = "default-insecure-blind-key-change-me";

    /**
     * 加密总开关。为兼容存量明文数据，可先置 false 平滑过渡，
     * 迁移完成后再置 true。默认开启。
     */
    private boolean enabled = true;
}
