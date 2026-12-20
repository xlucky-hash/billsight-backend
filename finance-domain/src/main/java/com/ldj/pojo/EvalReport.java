package com.ldj.pojo;

import lombok.Data;

import java.util.List;

/**
 * 贝叶斯引擎离线评测报告（VO，非表字段）
 * 用人工修正过的账单做留出集，量化贝叶斯分类的 Macro-F1 等指标
 */
@Data
public class EvalReport {

    /** 评测集样本总数 */
    private Integer sampleCount;

    /** 参与评测的分类总数（真实标签去重后） */
    private Integer categoryCount;

    /** 整体准确率 accuracy = 预测正确条数 / 样本总数 */
    private Double accuracy;

    /** Macro-F1：每个分类 F1 的算术平均（不受类别不均衡影响） */
    private Double macroF1;

    /** Macro-Precision */
    private Double macroPrecision;

    /** Macro-Recall */
    private Double macroRecall;

    /** 交叉验证折数 */
    private Integer fold;

    /** 各折 Macro-F1 的标准差 */
    private Double macroF1Std;

    /** 各折 Macro-F1 明细 */
    private List<Double> foldMacroF1List;

    /** 每个分类的明细指标 */
    private List<CategoryMetric> perCategory;

    @Data
    public static class CategoryMetric {
        private String category;
        private Integer sampleCount;
        private Integer correct;
        private Double precision;
        private Double recall;
        private Double f1;
    }
}
