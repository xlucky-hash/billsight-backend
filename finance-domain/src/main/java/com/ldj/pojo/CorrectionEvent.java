package com.ldj.pojo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CorrectionEvent {
    private Integer id;
    private Integer userId;
    private Integer txnId;
    private String feature;
    private Integer fromCategoryId;
    private Integer toCategoryId;
    // 原分类名 / 新分类名（JOIN category 得出，非表字段）
    private String fromCategoryName;
    private String toCategoryName;
    private String source;
    private LocalDateTime createdAt;
}
