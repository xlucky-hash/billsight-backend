package com.ldj.service.impl;

import com.ldj.mapper.CorrectionEventMapper;
import com.ldj.mapper.EngineMapper;
import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.EngineOverview;
import com.ldj.service.EngineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 智能引擎看板服务实现（纯只读，不修改任何业务数据）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EngineServiceImpl implements EngineService {

    private final EngineMapper engineMapper;
    private final CorrectionEventMapper correctionEventMapper;

    private static final int WORD_FREQ_TOP_N = 10;
    private static final int RECENT_CORRECTIONS_LIMIT = 10;

    @Override
    public EngineOverview overview(Integer userId) {
        EngineOverview overview = new EngineOverview();

        // 修正率
        Integer corrected = engineMapper.countCorrected(userId);
        Integer total = engineMapper.countTotalTxn(userId);
        double rate = (total == null || total == 0)
                ? 0.0
                : (corrected == null ? 0.0 : corrected * 100.0 / total);
        overview.setCorrectionRate(Math.round(rate * 10) / 10.0);

        // 分类准确率 = 100 - 修正率（首次分类即正确的占比，量化「闭环让引擎越用越准」的效果）
        overview.setAccuracyRate(Math.round((100.0 - rate) * 10) / 10.0);

        // 规则相关
        overview.setRuleCount(engineMapper.countRules(userId));
        overview.setTotalHitCount(engineMapper.sumHitCount(userId));
        overview.setRuleHitTrend(engineMapper.ruleHitTrend(userId));

        // 贝叶斯相关
        overview.setBayesCategoryCount(engineMapper.countBayesCategory());
        overview.setBayesWordCount(engineMapper.countBayesWord());
        overview.setWordFreqTop(engineMapper.wordFreqTop(WORD_FREQ_TOP_N));

        // 最近修正事件
        List<CorrectionEvent> recent = correctionEventMapper.selectRecent(userId, RECENT_CORRECTIONS_LIMIT);
        overview.setRecentCorrections(recent == null ? List.of() : recent);

        return overview;
    }
}
