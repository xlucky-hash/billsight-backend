package com.ldj.pojo;

import lombok.Data;

/**
 * 智能建议（报表页「发现消费问题」的闭环载体）
 * 由后端基于月度汇总数据用规则生成，每条建议可带一个动作
 */
@Data
public class Insight {
    /** 建议类型：CATEGORY_SPIKE / MERCHANT / BALANCE_NEGATIVE / INCOME_DROP / NONE */
    private String type;
    /** 建议标题 */
    private String title;
    /** 建议详情文案 */
    private String detail;
    /** 建议等级：warning / danger / info */
    private String level;
    /** 关联分类名（用于「查看明细」跳转筛选，可空） */
    private String categoryName;
    /** 关联分类ID（可空） */
    private Integer categoryId;
}
