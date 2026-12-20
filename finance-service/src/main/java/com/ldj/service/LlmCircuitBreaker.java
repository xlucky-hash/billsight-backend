package com.ldj.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 轻量级 LLM 熔断器 + 限流器。
 *
 * <p>设计目标：在不对第三方大模型服务做硬依赖的前提下，为 LLM 兜底调用提供
 * 容错能力，避免大模型服务抖动时把账单分类主链路拖垮。</p>
 *
 * <p>核心能力：</p>
 * <ul>
 *     <li><b>熔断</b>：连续失败达到阈值后进入 OPEN 状态，冷却期内直接短路，
 *         不再发起请求，快速降级到贝叶斯算法；冷却结束进入 HALF_OPEN 试探。</li>
 *     <li><b>限流</b>：滑动窗口内限制每秒请求次数，防止瞬时并发把大模型打爆。</li>
 *     <li><b>重试</b>：由调用方 {@code LlmServiceImpl} 配合指数退避完成（本组件只负责
 *         提供熔断/限流的"放行"判定与结果上报）。</li>
 * </ul>
 *
 * <p>实现说明：基于 {@link AtomicInteger}/{@link AtomicLong} 的无锁状态机，
 * 单例 Bean，天然线程安全，零第三方依赖。</p>
 */
@Slf4j
@Component
public class LlmCircuitBreaker {

    /**
     * 熔断状态机
     */
    private enum State {
        /** 闭合：正常工作 */
        CLOSED,
        /** 打开：连续失败过多，冷却期内直接短路 */
        OPEN,
        /** 半开：冷却结束，放行一次试探请求 */
        HALF_OPEN
    }

    // ==================== 可调参数 ====================

    /** 连续失败多少次后熔断打开 */
    private static final int FAILURE_THRESHOLD = 5;

    /** 熔断冷却时长（毫秒） */
    private static final long COOLDOWN_MS = Duration.ofSeconds(30).toMillis();

    /** 限流：每秒最多允许的请求数 */
    private static final int MAX_REQUESTS_PER_SECOND = 5;

    // ==================== 状态字段 ====================

    /** 当前熔断状态，volatile 保证多线程可见 */
    private volatile State state = State.CLOSED;

    /** 连续失败计数 */
    private final AtomicInteger failureCount = new AtomicInteger(0);

    /** 熔断打开的时间戳（毫秒） */
    private final AtomicLong openedAtMs = new AtomicLong(0);

    /** 限流滑动窗口起点（秒级时间戳） */
    private final AtomicLong windowStartSecond = new AtomicLong(System.currentTimeMillis() / 1000);

    /** 当前窗口内已放行的请求数 */
    private final AtomicInteger windowCount = new AtomicInteger(0);

    /**
     * 判断是否允许发起一次 LLM 请求。
     *
     * <p>返回 false 的两种情况：熔断打开（冷却期内）、或当前窗口已达限流上限。
     * 调用方收到 false 应直接走降级链路，不再发起真实请求。</p>
     */
    public boolean allowRequest() {
        // 1. 熔断判定
        State current = state;
        if (current == State.OPEN) {
            long now = System.currentTimeMillis();
            // 冷却期结束 -> 进入半开，放行一次试探
            if (now - openedAtMs.get() >= COOLDOWN_MS) {
                // 半开状态下只允许一个线程进入试探，其余仍短路
                if (compareAndSetState(State.OPEN, State.HALF_OPEN)) {
                    log.warn("[LLM熔断] 冷却结束，进入半开状态，放行一次试探请求");
                    return passRateLimit();
                } else {
                    return false;
                }
            }
            return false;
        }

        // 2. 限流判定（CLOSED / HALF_OPEN 都受限流约束）
        return passRateLimit();
    }

    /**
     * 滑动窗口限流：同一秒内请求数超过上限则拒绝。
     */
    private boolean passRateLimit() {
        long nowSecond = System.currentTimeMillis() / 1000;
        long windowStart = windowStartSecond.get();

        // 窗口滚动：进入新的秒级窗口则重置计数
        if (nowSecond != windowStart) {
            // CAS 更新窗口起点，成功者负责重置计数，避免多线程重复重置
            if (windowStartSecond.compareAndSet(windowStart, nowSecond)) {
                windowCount.set(0);
            }
        }

        int current = windowCount.incrementAndGet();
        if (current > MAX_REQUESTS_PER_SECOND) {
            log.warn("[LLM限流] 当前秒请求数超过 {} 次，触发限流拒绝", MAX_REQUESTS_PER_SECOND);
            return false;
        }
        return true;
    }

    /**
     * 上报一次成功。熔断器重置为 CLOSED，清零失败计数。
     */
    public void onSuccess() {
        failureCount.set(0);
        if (state != State.CLOSED) {
            state = State.CLOSED;
            log.info("[LLM熔断] 请求成功，熔断器恢复为闭合状态");
        }
    }

    /**
     * 上报一次失败。连续失败达到阈值则打开熔断。
     */
    public void onFailure() {
        int current = failureCount.incrementAndGet();
        if (current >= FAILURE_THRESHOLD && state == State.CLOSED) {
            // 只有 CLOSED 状态下才触发打开，HALF_OPEN 失败会在这里二次判定
            if (compareAndSetState(State.CLOSED, State.OPEN)) {
                openedAtMs.set(System.currentTimeMillis());
                log.error("[LLM熔断] 连续失败 {} 次，熔断器打开，冷却 {} 秒", current, COOLDOWN_MS / 1000);
            }
        }
        // HALF_OPEN 试探失败 -> 立即重新打开熔断
        if (state == State.HALF_OPEN) {
            if (compareAndSetState(State.HALF_OPEN, State.OPEN)) {
                openedAtMs.set(System.currentTimeMillis());
                log.error("[LLM熔断] 半开试探失败，熔断器重新打开");
            }
        }
    }

    /**
     * 当前熔断是否处于打开（短路）状态，供外部查询/看板展示。
     */
    public boolean isOpen() {
        return state == State.OPEN;
    }

    /**
     * CAS 更新状态，避免多线程竞态。
     */
    private synchronized boolean compareAndSetState(State expected, State target) {
        if (state == expected) {
            state = target;
            return true;
        }
        return false;
    }

    /** 当前连续失败次数，供日志/看板查询。 */
    public int getFailureCount() {
        return failureCount.get();
    }

    /** 当前熔断状态名，供日志/看板查询。 */
    public String getStateName() {
        return state.name();
    }
}
