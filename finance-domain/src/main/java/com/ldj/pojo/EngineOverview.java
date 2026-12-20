package com.ldj.pojo;

import lombok.Data;

import java.util.List;

/**
 * 智能引擎看板：只读汇总数据（VO，非表字段）
 * 用于向评委展示「规则反哺 + 贝叶斯学习 + 修正闭环」的可视化证据
 */
@Data
public class EngineOverview {

    /** 修正率（%）：被用户改过分类的账单 / 全部账单 */
    private Double correctionRate;

    /** 分类准确率（%）：首次分类即正确的账单占比 = 100 - 修正率，量化闭环效果 */
    private Double accuracyRate;

    /** 用户规则总数 */
    private Integer ruleCount;

    /** 规则累计命中总次数 */
    private Integer totalHitCount;

    /** 贝叶斯已学习的分类数 */
    private Integer bayesCategoryCount;

    /** 贝叶斯词频库词条总数 */
    private Integer bayesWordCount;

    /** 规则命中趋势（按天累计 hit_count） */
    private List<RuleHitTrend> ruleHitTrend;

    /** 贝叶斯词频 Top N */
    private List<WordFreqItem> wordFreqTop;

    /** 最近修正事件流 */
    private List<CorrectionEvent> recentCorrections;

    @Data
    public static class RuleHitTrend {
        private String date;
        private Integer hitCount;
    }

    @Data
    public static class WordFreqItem {
        private String categoryName;
        private String word;
        private Integer freqCount;
    }
}
