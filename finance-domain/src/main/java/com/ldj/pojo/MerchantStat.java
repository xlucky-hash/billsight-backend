package com.ldj.pojo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 商户聚合统计（报表「TOP 商户 / 高频消费」建议用）
 */
@Data
public class MerchantStat {
    /** 商户名（对方名称） */
    private String name;
    /** 金额合计 */
    private BigDecimal amount;
    /** 交易笔数 */
    private Integer count;
}
