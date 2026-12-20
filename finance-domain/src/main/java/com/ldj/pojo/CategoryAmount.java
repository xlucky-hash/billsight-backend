package com.ldj.pojo;

import lombok.Data;

import java.math.BigDecimal;

/**
 * 报表分类聚合项（一级分类）
 * 对应 API 文档 8.1 中的 expenseByCategory / incomeByCategory 元素
 */
@Data
public class CategoryAmount {
    /** 一级分类ID */
    private Integer categoryId;
    /** 分类名 */
    private String name;
    /** 金额 */
    private BigDecimal amount;
    /** 占比 0~1 */
    private BigDecimal ratio;
}
