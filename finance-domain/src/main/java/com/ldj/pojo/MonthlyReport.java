package com.ldj.pojo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 月度报表
 * 对应 API 文档 8.1 的响应数据
 */
@Data
public class MonthlyReport {
    /** 收入合计 */
    private BigDecimal incomeTotal;
    /** 支出合计 */
    private BigDecimal expenseTotal;
    /** 支出构成（一级分类） */
    private List<CategoryAmount> expenseByCategory;
    /** 收入构成（一级分类） */
    private List<CategoryAmount> incomeByCategory;
    /** 近月趋势 */
    private List<TrendPoint> monthlyTrend;
}
