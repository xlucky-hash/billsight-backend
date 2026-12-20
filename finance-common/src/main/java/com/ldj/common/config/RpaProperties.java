package com.ldj.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RPA 常驻服务配置。
 *
 * <p>宿主机上运行 rpa_server.py 常驻服务，后端容器通过 host.docker.internal
 * 访问它来触发支付宝网页版扫码爬取。此配置承载服务地址与共享密钥鉴权。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "rpa")
public class RpaProperties {

    /** 是否启用 RPA 采集通道（true 时优先走 RPA，失败降级 Mock） */
    private boolean enabled;

    /** RPA 常驻服务地址，如 http://host.docker.internal:9000 */
    private String baseUrl;

    /** 共享密钥（请求头 X-RPA-KEY） */
    private String sharedKey;

    /** 调 RPA 服务的超时（毫秒），扫码爬取耗时较长，默认给足 */
    private int timeoutMs = 180000;
}
