package com.ldj.pojo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 月度收支趋势点
 * 对应 API 文档 8.1 中的 monthlyTrend 元素
 */
@Data
public class TrendPoint {
    /** 月份 yyyy-MM */
    private String month;
    /** 收入 */
    private BigDecimal income;
    /** 支出 */
    private BigDecimal expense;
}
