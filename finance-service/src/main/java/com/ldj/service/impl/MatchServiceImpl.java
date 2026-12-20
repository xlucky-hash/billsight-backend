package com.ldj.service.impl;

import com.ldj.mapper.MatchMapper;
import com.ldj.pojo.MatchResult;
import com.ldj.pojo.sysRule;
import com.ldj.pojo.UserRule;
import com.ldj.service.MatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 规则匹配服务。
 * 为避免「每条账单都重复查询 user_rule / sys_rule」导致的 N+1 查询与并发连接耗尽问题，
 * 这里对规则列表做内存缓存（带短 TTL），导入批次内大量账单分类时复用同一份规则数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MatchServiceImpl implements MatchService {
    private final MatchMapper matchMapper;
    private final MatchMethod matchMethod;

    /** 规则缓存过期时间（毫秒）。导入批次内规则表基本不变，30s TTL 足以覆盖整个批次分类，避免重复查库 */
    private static final long CACHE_TTL_MS = 30_000L;

    /** 用户规则缓存：userId -> 缓存条目 */
    private final ConcurrentHashMap<Integer, CacheEntry<List<UserRule>>> userRuleCache = new ConcurrentHashMap<>();

    /** 系统规则缓存（全局一份） */
    private volatile CacheEntry<List<sysRule>> systemRuleCache;

    @Override
    public Optional<MatchResult> match(Integer userId, String text) {
        // 1.判断文本是否为空
        if (text == null || text.isBlank()) return Optional.empty();
        // 2.格式化文本
        text = matchMethod.normalize(text);
        // 3.查找规则（带缓存，避免每条账单重复查库）
        List<UserRule> userRules = getUserRules(userId);
        List<sysRule> systemRules = getSystemRules();
        // 4.进行规则匹配
        // 精确匹配
        for (UserRule rule : userRules) {
            if (text.equals(rule.getFeature())) {
                matchMethod.updateUserRuleHitCount(rule);
                return Optional.of(matchMethod.buildResult(rule.getCategoryId(), rule.getId(), "USER", true, rule.getHitCount(), rule.getWeight()));
            }
        }

        for (sysRule rule : systemRules) {
            if (text.equals(rule.getKeyword())) {
                matchMethod.updateSystemRuleHitCount(rule);
                return Optional.of(matchMethod.buildResult(rule.getCategoryId(), rule.getId(), "SYSTEM", true, null, null));
            }
        }
        // 模糊匹配
        for (UserRule rule : userRules) {
            if (text.contains(rule.getFeature())) {
                matchMethod.updateUserRuleHitCount(rule);
                return Optional.of(matchMethod.buildResult(rule.getCategoryId(), rule.getId(), "USER", false, rule.getHitCount(), rule.getWeight()));
            }
        }

        for (sysRule rule : systemRules) {
            if (text.contains(rule.getKeyword())) {
                matchMethod.updateSystemRuleHitCount(rule);
                return Optional.of(matchMethod.buildResult(rule.getCategoryId(), rule.getId(), "SYSTEM", false, null, null));
            }
        }
        // 匹配失败返回空的
        return Optional.empty();
    }

    /** 获取用户规则（带缓存） */
    private List<UserRule> getUserRules(Integer userId) {
        CacheEntry<List<UserRule>> entry = userRuleCache.get(userId);
        if (entry != null && !entry.isExpired()) {
            return entry.value;
        }
        List<UserRule> rules = matchMapper.selectAllUserRuleById(userId);
        userRuleCache.put(userId, new CacheEntry<>(rules));
        return rules;
    }

    /** 获取系统规则（全局缓存一份） */
    private List<sysRule> getSystemRules() {
        CacheEntry<List<sysRule>> entry = systemRuleCache;
        if (entry != null && !entry.isExpired()) {
            return entry.value;
        }
        List<sysRule> rules = matchMapper.selectAllSystemRuleById(null);
        systemRuleCache = new CacheEntry<>(rules);
        return rules;
    }

    /** 规则缓存条目 */
    private static class CacheEntry<T> {
        final T value;
        final long expireAt;

        CacheEntry(T value) {
            this.value = value;
            this.expireAt = System.currentTimeMillis() + CACHE_TTL_MS;
        }

        boolean isExpired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
