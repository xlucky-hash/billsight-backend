package com.ldj.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 贝叶斯分类结果：不仅返回最高分分类，还返回归一化后的 Top3 候选，
 * 供「低置信度 Top3 推荐」使用。
 */
@Data
@NoArgsConstructor
public class BayesResult {

    /** 最高分分类名 */
    private String bestCategory;

    /** 最高分原始分数（似然乘积，量纲很小，仅用于内部比较） */
    private double bestScore;

    /** 前 3 个候选分类（概率已归一化，三者之和 = 1） */
    private List<Candidate> candidates;

    /**
     * 单个候选分类。
     */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Candidate {
        /** 分类名 */
        private String category;
        /** 归一化概率（0~1，Top3 内部三者之和 = 1） */
        private double probability;
    }
}
