package com.ldj.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 判重指纹 HMAC 盲索引配置。
 * 密钥通过环境变量 BILL_DEDUP_HMAC_KEY 注入，避免明文写死在代码里。
 */
@Data
@Component
@ConfigurationProperties(prefix = "bill.dedup")
public class BillDedupProperties {

    /** HMAC 密钥；未配置时使用兜底默认值（仅用于本地开发，生产必须注入） */
    private String hmacKey = "default-insecure-hmac-key-change-me";

    /** 切换 HMAC 后，历史 SHA-256 指纹是否已迁移（迁移完成后置 true） */
    private boolean migrated = true;
}
