package com.ldj.pojo;

import lombok.Data;

/**
 * 评测集样本：一笔被人工修正过的账单，携带真实分类标签
 */
@Data
public class EvalSample {
    private Integer id;
    private String counterpartyEnc;  // 商户名（文本特征）
    private String summary;          // 摘要（文本特征）
    private Integer categoryId;      // 真实分类ID（人工标注）
    private String categoryName;     // 真实分类名
}
