package com.ldj.pojo;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OCR 识别结果可信度评分。
 * 可信度 = Σ(通过字段权重) / Σ(全部字段权重)，取值 0~1。
 */
@Data
public class OcrConfidence {

    /** 综合可信度（0~1） */
    private double score;

    /** 是否可信（score >= 阈值） */
    private boolean reliable;

    /** 逐字段校验结果：字段类型 -> 是否通过 */
    private Map<String, Boolean> fieldResults = new LinkedHashMap<>();

    /** 可疑字段说明（用于前端高亮 + 人工复核提示） */
    private Map<String, String> suspiciousFields = new LinkedHashMap<>();

    /** 字段缺失/异常汇总说明 */
    private String summary;
}
