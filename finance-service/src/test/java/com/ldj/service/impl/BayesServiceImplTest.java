package com.ldj.service.impl;

import com.ldj.mapper.BayesCategoryStatMapper;
import com.ldj.mapper.BayesWordFreqMapper;
import com.ldj.pojo.BayesCategoryStat;
import com.ldj.pojo.BayesResult;
import com.ldj.pojo.BayesWordFreq;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * 朴素贝叶斯分类服务单元测试。
 * 仅 mock Mapper 层，验证 predict() 的归一化概率、Top3 排序与边界行为。
 */
@ExtendWith(MockitoExtension.class)
class BayesServiceImplTest {

    @Mock
    private BayesCategoryStatMapper bayesCategoryStatMapper;

    @Mock
    private BayesWordFreqMapper bayesWordFreqMapper;

    private BayesServiceImpl bayesService;

    @BeforeEach
    void setUp() {
        bayesService = new BayesServiceImpl(bayesCategoryStatMapper, bayesWordFreqMapper);

        // 构造两个分类的统计种子：餐饮（doc 多、词集中）、交通（doc 少）
        BayesCategoryStat food = new BayesCategoryStat();
        food.setCategoryName("餐饮");
        food.setDocCount(100);
        food.setTotalWords(300);

        BayesCategoryStat traffic = new BayesCategoryStat();
        traffic.setCategoryName("交通");
        traffic.setDocCount(30);
        traffic.setTotalWords(80);

        when(bayesCategoryStatMapper.selectAll()).thenReturn(List.of(food, traffic));

        // 餐饮分类下 "奶茶"、"咖啡" 高频
        BayesWordFreq milkTea = new BayesWordFreq();
        milkTea.setCategoryName("餐饮");
        milkTea.setWord("奶茶");
        milkTea.setFreqCount(50);

        BayesWordFreq coffee = new BayesWordFreq();
        coffee.setCategoryName("餐饮");
        coffee.setWord("咖啡");
        coffee.setFreqCount(40);

        // 交通分类下 "地铁" 高频
        BayesWordFreq metro = new BayesWordFreq();
        metro.setCategoryName("交通");
        metro.setWord("地铁");
        metro.setFreqCount(25);

        when(bayesWordFreqMapper.selectAll()).thenReturn(List.of(milkTea, coffee, metro));

        bayesService.load();
    }

    @Test
    void predict_returnsTop3WithNormalizedProbabilities() {
        Optional<BayesResult> result = bayesService.predict("奶茶 咖啡 地铁");

        assertThat(result).isPresent();
        BayesResult bayesResult = result.get();
        assertThat(bayesResult.getBestCategory()).isEqualTo("餐饮");
        // Top3 候选恰好覆盖全部两个分类
        assertThat(bayesResult.getCandidates()).hasSize(2);

        // 归一化：所有候选概率之和 = 1
        double sum = bayesResult.getCandidates().stream()
                .mapToDouble(BayesResult.Candidate::getProbability)
                .sum();
        assertThat(sum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));

        // 第一名概率 >= 后续候选
        double first = bayesResult.getCandidates().get(0).getProbability();
        assertThat(first).isGreaterThanOrEqualTo(bayesResult.getCandidates().get(1).getProbability());
    }

    @Test
    void predict_blankText_returnsEmpty() {
        assertThat(bayesService.predict("   ")).isEmpty();
        assertThat(bayesService.predict(null)).isEmpty();
    }

    @Test
    void predict_unseenWord_stillReturnsResult() {
        // 未出现的词按 (0+1)/(totalWords+T) 平滑，不应 NPE，且能返回结果
        Optional<BayesResult> result = bayesService.predict("未知词XYZ");
        assertThat(result).isPresent();
        assertThat(result.get().getCandidates()).isNotEmpty();
    }

    @Test
    void predict_withoutLoading_returnsEmpty() {
        // 从未 load() 过语料库（totalDoc==0）时，predict 应返回 empty 而非抛异常
        BayesServiceImpl freshService = new BayesServiceImpl(bayesCategoryStatMapper, bayesWordFreqMapper);
        assertThat(freshService.predict("任意文本")).isEmpty();
    }
}
