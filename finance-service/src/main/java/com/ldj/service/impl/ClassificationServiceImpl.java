package com.ldj.service.impl;


import com.ldj.mapper.CategoriesMapper;
import com.ldj.pojo.BayesResult;
import com.ldj.pojo.MatchResult;
import com.ldj.pojo.Txn;
import com.ldj.service.BayesService;
import com.ldj.service.ClassificationService;
import com.ldj.service.LlmService;
import com.ldj.service.MatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClassificationServiceImpl implements ClassificationService {
    private final BayesService bayesService;
    private final LlmService llmService;
    private final MatchService matchService;
    private final CategoriesMapper categoriesMapper;
    private final ObjectMapper objectMapper;

    // 指定阈值
    public static final double matchThreshold = 0.6;
    /** 贝叶斯采纳阈值：归一化后第一名的概率（0~1）达到此值才采纳贝叶斯结果。
     *  注意：不能用似然乘积 bestScore 与阈值比较（量纲约 10^-20，永远小于阈值），
     *  改用归一化概率 topProbability 判定，让贝叶斯分支在 LLM 之前真正生效。 */
    public static final double bayesThreshold = 0.4;
    /** 低置信度阈值：归一化后第一名概率低于此值，展示 Top3 候选 */
    public static final double LOW_CONFIDENCE_THRESHOLD = 0.6;

    // 兜底分类：与 category 字典表种子数据对齐（收入→其他收入 id=8，支出→其他支出 id=9）
    public static final Integer DEFAULT_INCOME_CATEGORY_ID = 8;
    public static final Integer DEFAULT_EXPENSE_CATEGORY_ID = 9;
    public static final boolean LLM_FEEDBACK_ENABLED = true;


    @Override
    public void classify(Txn txn) {
        if(txn == null) return;

        String counterparty = txn.getCounterpartyEnc() == null ? "" : txn.getCounterpartyEnc();
        String summary = txn.getSummary() == null ? "" : txn.getSummary();
        String text = counterparty + "," + summary;

        // 双引擎共识
        // 1. 调用用户匹配规则
        Optional<MatchResult> matchResult = matchService.match(txn.getUserId(), text);
        Optional<BayesResult> bayesResult = bayesService.predict(text);

        // 规则是否命中
        boolean matchHit = matchResult.isPresent() && matchResult.get().confidence() >= matchThreshold;
        boolean bayesHit = false;
        Integer bayesCategoryId = null;
        if(bayesResult.isPresent() && topProbability(bayesResult.get()) >= bayesThreshold)
        {
            bayesCategoryId = getCategoryId(bayesResult.get().getBestCategory());
            bayesHit = (bayesCategoryId != null);
        }
        // 情况1：规则命中 且 贝叶斯也同意同一分类 → 多引擎共识（置信度取两者较大）
        if(matchHit && bayesHit && matchResult.get().categoryId().equals(bayesCategoryId))
        {
            txn.setCategoryId(matchResult.get().categoryId());
            txn.setClassifySource("CONSENSUS");
            txn.setConfidence(Math.max(matchResult.get().confidence(), topProbability(bayesResult.get())));
            log.info("多引擎共识命中：规则与贝叶斯一致，分类ID={}，置信度={}",
                    matchResult.get().categoryId(), txn.getConfidence());
            return;
        }


        // 情况2：仅规则命中（规则一票否决，用户亲手配置）
        if(matchHit)
        {
            txn.setCategoryId(matchResult.get().categoryId());
            txn.setClassifySource("RULE");
            txn.setConfidence(matchResult.get().confidence());
            log.info("匹配成功，分类引擎模式为RULE");
            return;
        }

        // 情况3：仅贝叶斯命中（归一化第一名概率达标）
        if(bayesHit)
        {
            txn.setCategoryId(bayesCategoryId);
            txn.setConfidence(topProbability(bayesResult.get()));
            txn.setClassifySource("NB");
            fillCandidatesIfLowConfidence(txn, bayesResult.get());
            log.info("匹配模式为：{}，正确率为：{}", "贝叶斯算法", txn.getConfidence());
            return;
        }

        Optional<String> llmResult = llmService.classify(txn.getCounterpartyEnc(), txn.getSummary());
        if (llmResult.isPresent())
        {
            Integer categoryId = getCategoryId(llmResult.get());
            if(categoryId != null)
            {
                txn.setCategoryId(categoryId);
                txn.setClassifySource("LLM");
                txn.setConfidence(1.0);
                log.info("匹配模式为：{}，正确率为：{}", "大模型", 100.0);

                // 训练贝叶斯算法
                feedbackToBayes(txn, llmResult.get());
                return;
            }
        }
        log.warn("连接超时，降级为贝叶斯算法");
        if(bayesResult.isPresent())
        {
            Integer categoryId = getCategoryId(bayesResult.get().getBestCategory());
            if(categoryId != null)
            {
                txn.setCategoryId(categoryId);
                txn.setConfidence(topProbability(bayesResult.get()));
                txn.setClassifySource("NB");
                fillCandidatesIfLowConfidence(txn, bayesResult.get());
                log.info("大模型连接超时，降级为贝叶斯算法，置信度为：{}", txn.getConfidence());
                return;
            }
        }
        // 终极兜底：按收支方向归入「其他收入/其他支出」，保证每笔账单都有真实分类名，不再出现“未分类”
        Integer defaultCategoryId = "EXPENSE".equalsIgnoreCase(txn.getDirection())
                ? DEFAULT_EXPENSE_CATEGORY_ID : DEFAULT_INCOME_CATEGORY_ID;
        txn.setCategoryId(defaultCategoryId);
        txn.setConfidence(0.0);
        txn.setClassifySource("DEFAULT"); // 终极兜底
        log.error("降级失败：所有模型均无有效结果，置为默认分类(其他)");
    }

    private Integer getCategoryId(String key) {
        return categoriesMapper.selectIdByName(key);
    }

    /**
     * 取归一化后的最高概率（0~1）：即 Top3 候选里的第一名概率。
     * 若候选为空则回退到 0，避免 NPE。
     */
    private double topProbability(BayesResult result) {
        if (result == null || result.getCandidates() == null || result.getCandidates().isEmpty()) {
            return 0.0;
        }
        return result.getCandidates().getFirst().getProbability();
    }

    /**
     * 低置信度判定：归一化后第一名的概率 < 阈值时，
     * 把 Top3 候选写入 txn.candidatesJson，供前端展示候选按钮。
     */
    private void fillCandidatesIfLowConfidence(Txn txn, BayesResult result) {
        if (result == null || result.getCandidates() == null || result.getCandidates().isEmpty()) {
            return;
        }
        double topProbability = result.getCandidates().getFirst().getProbability();
        if (topProbability >= LOW_CONFIDENCE_THRESHOLD) {
            return;
        }
        try {
            txn.setCandidatesJson(objectMapper.writeValueAsString(result.getCandidates()));
        } catch (Exception e) {
            log.warn("Top3 候选序列化失败，跳过：{}", e.getMessage());
        }
    }
    private void feedbackToBayes(Txn txn, String llmCategoryName)
    {
        if(!LLM_FEEDBACK_ENABLED)
        {
            return;
        }
        try
        {
            Integer categoryId = getCategoryId(llmCategoryName);
            if(categoryId == null){
                log.warn("[反哺] LLM 分类「{}」不在字典中，跳过反哺", llmCategoryName);
                return;
            }
            String counterparty  = txn.getCounterpartyEnc() == null ? "" : txn.getCounterpartyEnc();
            String summary = txn.getSummary() == null ? "" : txn.getSummary();
            String trainText = counterparty + summary;
            if(trainText.isBlank())
            {
                log.warn("[反哺] 训练文本为空，跳过反哺");
                return;
            }
            bayesService.train(llmCategoryName, trainText);
            log.info("[反哺] LLM 命中分类「{}」，已自动反哺贝叶斯，文本={}", llmCategoryName, trainText);
        }catch (Exception e) {
            // 反哺失败绝不影响主分类流程，仅记录日志
            log.warn("[反哺] LLM 结果反哺贝叶斯失败：{}", e.getMessage());
        }
    }
}
