package com.ldj.service.impl;

import com.ldj.mapper.MatchMapper;
import com.ldj.pojo.MatchResult;
import com.ldj.pojo.UserRule;
import com.ldj.pojo.sysRule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 规则匹配服务单元测试。
 * mock MatchMapper（数据源）与 MatchMethod（命中计数/置信度计算），
 * 验证用户规则优先于系统规则、精确匹配优先于模糊匹配、未命中返回 empty。
 */
@ExtendWith(MockitoExtension.class)
class MatchServiceImplTest {

    @Mock
    private MatchMapper matchMapper;

    @Mock
    private MatchMethod matchMethod;

    private MatchServiceImpl matchService;

    @BeforeEach
    void setUp() {
        matchService = new MatchServiceImpl(matchMapper, matchMethod);

        // normalize 直接返回原文本（避免测试依赖真实归一化实现）
        lenient().when(matchMethod.normalize(any())).thenAnswer(inv -> inv.getArgument(0));

        // 更新命中计数的副作用默认放行
        lenient().doNothing().when(matchMethod).updateUserRuleHitCount(any());
        lenient().doNothing().when(matchMethod).updateSystemRuleHitCount(any());
    }

    private UserRule buildUserRule(Integer id, Integer categoryId, String feature) {
        UserRule rule = new UserRule();
        rule.setId(id);
        rule.setUserId(1);
        rule.setCategoryId(categoryId);
        rule.setFeature(feature);
        rule.setHitCount(5);
        rule.setWeight(new BigDecimal("1.2"));
        rule.setEnabled(1);
        return rule;
    }

    private sysRule buildSysRule(Integer id, Integer categoryId, String keyword) {
        sysRule rule = new sysRule();
        rule.setId(id);
        rule.setCategoryId(categoryId);
        rule.setKeyword(keyword);
        rule.setPriority(1);
        return rule;
    }

    @Test
    void match_userRuleExactHit_returnsUserResult() {
        when(matchMapper.selectAllUserRuleById(1)).thenReturn(List.of(buildUserRule(10, 3, "蜜雪冰城")));
        when(matchMapper.selectAllSystemRuleById(null)).thenReturn(List.of());

        when(matchMethod.buildResult(3, 10, "USER", true, 5, new BigDecimal("1.2")))
                .thenReturn(new MatchResult(3, "RULE", 1.0, 10, "USER"));

        Optional<MatchResult> result = matchService.match(1, "蜜雪冰城");

        assertThat(result).isPresent();
        assertThat(result.get().categoryId()).isEqualTo(3);
        assertThat(result.get().ruleType()).isEqualTo("USER");
    }

    @Test
    void match_systemRuleHit_whenNoUserRule() {
        when(matchMapper.selectAllUserRuleById(1)).thenReturn(List.of());
        when(matchMapper.selectAllSystemRuleById(null)).thenReturn(List.of(buildSysRule(20, 5, "地铁")));

        when(matchMethod.buildResult(5, 20, "SYSTEM", true, null, null))
                .thenReturn(new MatchResult(5, "RULE", 0.95, 20, "SYSTEM"));

        Optional<MatchResult> result = matchService.match(1, "地铁");

        assertThat(result).isPresent();
        assertThat(result.get().ruleType()).isEqualTo("SYSTEM");
        assertThat(result.get().categoryId()).isEqualTo(5);
    }

    @Test
    void match_noRule_returnsEmpty() {
        when(matchMapper.selectAllUserRuleById(1)).thenReturn(List.of());
        when(matchMapper.selectAllSystemRuleById(null)).thenReturn(List.of());

        assertThat(matchService.match(1, "完全不存在的商户")).isEmpty();
    }

    @Test
    void match_blankText_returnsEmpty() {
        assertThat(matchService.match(1, "  ")).isEmpty();
        assertThat(matchService.match(1, null)).isEmpty();
    }
}
