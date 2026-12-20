package com.ldj.common.config;

import com.ldj.config.EncryptProperties;
import com.ldj.config.EncryptedStringTypeHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;

/**
 * 加密框架启动装配：把 {@link EncryptProperties} 注入到
 * {@link EncryptedStringTypeHandler} 的静态字段中。
 *
 * <p>为什么这么绕：MyBatis 的 TypeHandler 由 MyBatis 反射实例化，不在 Spring 容器内，
 * 无法直接 @Autowired。因此在应用启动阶段，由本配置类把密钥一次性写进 TypeHandler 的
 * 静态字段，实现「配置 → 加解密」的桥接。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class EncryptorConfig {

    private final EncryptProperties encryptProperties;

    @PostConstruct
    public void init() {
        EncryptedStringTypeHandler.setEncryptProperties(encryptProperties);
        log.info("加密框架已装配：enabled={}，AES 密钥{}，盲索引密钥{}",
                encryptProperties.isEnabled(),
                encryptProperties.getKey() == null || encryptProperties.getKey().isEmpty()
                        ? "【未配置，请注入 FINANCE_ENC_KEY】" : "已加载",
                encryptProperties.getBlindKey() == null || encryptProperties.getBlindKey().isEmpty()
                        ? "【未配置，请注入 FINANCE_BLIND_KEY】" : "已加载");
    }
}
