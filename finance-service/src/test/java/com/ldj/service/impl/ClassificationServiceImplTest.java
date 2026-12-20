package com.ldj.service.impl;

import com.ldj.mapper.CategoriesMapper;
import com.ldj.pojo.BayesResult;
import com.ldj.pojo.MatchResult;
import com.ldj.pojo.Txn;
import com.ldj.service.BayesService;
import com.ldj.service.LlmService;
import com.ldj.service.MatchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * 分类降级链路单元测试。
 * mock 规则 / 贝叶斯 / 大模型 / 分类字典，验证
 * RULE → NB → LLM → 降级NB → DEFAULT 的完整链路，并重点回归
 * 「贝叶斯阈值改用归一化概率 0.4」后 NB 分支能真正生效。
 */
@ExtendWith(MockitoExtension.class)
class ClassificationServiceImplTest {

    @Mock
    private BayesService bayesService;

    @Mock
    private LlmService llmService;

    @Mock
    private MatchService matchService;

    @Mock
    private CategoriesMapper categoriesMapper;

    private ClassificationServiceImpl classificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        classificationService = new ClassificationServiceImpl(
                bayesService, llmService, matchService, categoriesMapper, objectMapper);
    }

    private Txn newTxn() {
        Txn txn = new Txn();
        txn.setUserId(1);
        txn.setDirection("EXPENSE");
        txn.setCounterpartyEnc("测试商户");
        txn.setSummary("测试摘要");
        return txn;
    }

    private BayesResult bayesResult(double topProbability, String bestCategory) {
        BayesResult result = new BayesResult();
        result.setBestCategory(bestCategory);
        result.setBestScore(1e-20); // 似然乘积：极小，用于验证「不再用它做阈值判定」
        result.setCandidates(List.of(
                new BayesResult.Candidate(bestCategory, topProbability),
                new BayesResult.Candidate("其他类别", 1.0 - topProbability)
        ));
        return result;
    }

    @Test
    void classify_ruleHit_usesRuleAndReturns() {
        when(matchService.match(eq(1), anyString()))
                .thenReturn(Optional.of(new MatchResult(3, "RULE", 0.95, 10, "USER")));

        Txn txn = newTxn();
        classificationService.classify(txn);

        assertThat(txn.getCategoryId()).isEqualTo(3);
        assertThat(txn.getClassifySource()).isEqualTo("RULE");
    }

    @Test
    void classify_bayesConfident_usesBayesBeforeLlm() {
        // 规则未命中
        when(matchService.match(eq(1), anyString())).thenReturn(Optional.empty());
        // 贝叶斯归一化第一名概率 0.7 >= 0.4 → 应直接采纳 NB，不调用 LLM
        when(bayesService.predict(anyString()))
                .thenReturn(Optional.of(bayesResult(0.7, "餐饮")));
        when(categoriesMapper.selectIdByName("餐饮")).thenReturn(2);

        Txn txn = newTxn();
        classificationService.classify(txn);

        assertThat(txn.getClassifySource()).isEqualTo("NB");
        assertThat(txn.getCategoryId()).isEqualTo(2);
        // 置信度 = 归一化概率 0.7
        assertThat(txn.getConfidence()).isCloseTo(0.7, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void classify_bayesBelowThreshold_fallsToLlm() {
        // 规则未命中
        when(matchService.match(eq(1), anyString())).thenReturn(Optional.empty());
        // 贝叶斯归一化第一名概率 0.35 < 0.4 → 不采纳，转 LLM
        when(bayesService.predict(anyString()))
                .thenReturn(Optional.of(bayesResult(0.35, "餐饮")));
        // LLM 成功
        when(llmService.classify(anyString(), anyString())).thenReturn(Optional.of("购物"));
        when(categoriesMapper.selectIdByName("购物")).thenReturn(4);

        Txn txn = newTxn();
        classificationService.classify(txn);

        assertThat(txn.getClassifySource()).isEqualTo("LLM");
        assertThat(txn.getCategoryId()).isEqualTo(4);
        assertThat(txn.getConfidence()).isEqualTo(1.0);
    }

    @Test
    void classify_llmFails_degradesToBayes() {
        // 规则未命中
        when(matchService.match(eq(1), anyString())).thenReturn(Optional.empty());
        // 贝叶斯概率低，不采纳
        when(bayesService.predict(anyString()))
                .thenReturn(Optional.of(bayesResult(0.3, "交通")));
        // LLM 失败
        when(llmService.classify(anyString(), anyString())).thenReturn(Optional.empty());
        when(categoriesMapper.selectIdByName("交通")).thenReturn(5);

        Txn txn = newTxn();
        classificationService.classify(txn);

        // LLM 失败后降级回贝叶斯（无阈值门槛，直接采纳）
        assertThat(txn.getClassifySource()).isEqualTo("NB");
        assertThat(txn.getCategoryId()).isEqualTo(5);
    }

    @Test
    void classify_allFail_usesDefaultCategory() {
        // 规则未命中
        when(matchService.match(eq(1), anyString())).thenReturn(Optional.empty());
        // 贝叶斯无结果
        when(bayesService.predict(anyString())).thenReturn(Optional.empty());
        // LLM 失败
        when(llmService.classify(anyString(), anyString())).thenReturn(Optional.empty());

        Txn txn = newTxn(); // direction = EXPENSE
        classificationService.classify(txn);

        assertThat(txn.getClassifySource()).isEqualTo("DEFAULT");
        assertThat(txn.getCategoryId()).isEqualTo(ClassificationServiceImpl.DEFAULT_EXPENSE_CATEGORY_ID);
        assertThat(txn.getConfidence()).isEqualTo(0.0);
    }
}
