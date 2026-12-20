package com.ldj.service;

import com.ldj.pojo.Insight;
import com.ldj.pojo.LlmInsight;
import com.ldj.pojo.MonthlyReport;

import java.util.List;
import java.util.function.Consumer;

/**
 * 报表服务
 */
public interface ReportService {

    /**
     * 查询月度报表
     *
     * @param year      年
     * @param month     月（1-12）
     * @param accountId 账户ID（可空，为空则全部账户合并）
     */
    MonthlyReport monthlyReport(Integer year, Integer month, Integer accountId);

    /**
     * 查询月度报表（显式指定用户，供分享访问等无登录态场景使用）
     *
     * @param userId    用户ID（由调用方显式传入，避免依赖 ThreadLocal）
     * @param year      年
     * @param month     月（1-12）
     * @param accountId 账户ID（可空，为空则全部账户合并）
     */
    MonthlyReport monthlyReport(Integer userId, Integer year, Integer month, Integer accountId);

    /**
     * 查询智能建议（消费问题发现）
     *
     * @param year      年
     * @param month     月（1-12）
     * @param accountId 账户ID（可空）
     */
    List<Insight> insights(Integer year, Integer month, Integer accountId);

    /**
     * 查询 AI 消费洞察（大模型生成，失败时规则兜底，永远有内容返回）
     *
     * @param year      年
     * @param month     月（1-12）
     * @param accountId 账户ID（可空）
     */
    LlmInsight llmInsight(Integer year, Integer month, Integer accountId);

    /**
     * 流式查询 AI 消费洞察：大模型增量文本通过 onChunk 逐块回调；失败时把规则兜底文案
     * 一次性通过 onChunk 推送。返回值标识本次是否命中真实大模型（false = 规则兜底）。
     *
     * @param userId    当前用户ID（由调用方在请求线程取出显式传入，避免 ThreadLocal 跨线程失效）
     * @param year      年
     * @param month     月（1-12）
     * @param accountId 账户ID（可空）
     * @param onChunk   增量文本回调
     * @return true=大模型生成；false=规则兜底
     */
    boolean streamInsight(Integer userId, Integer year, Integer month, Integer accountId, Consumer<String> onChunk);
}
