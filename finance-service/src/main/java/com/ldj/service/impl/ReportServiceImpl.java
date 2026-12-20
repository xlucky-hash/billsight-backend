package com.ldj.service.impl;

import com.ldj.config.EncryptProperties;
import com.ldj.utlis.AesGcmEncryptor;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.ReportMapper;
import com.ldj.pojo.CategoryAmount;
import com.ldj.pojo.Insight;
import com.ldj.pojo.LlmInsight;
import com.ldj.pojo.MerchantStat;
import com.ldj.pojo.MonthlyReport;
import com.ldj.pojo.TrendPoint;
import com.ldj.service.LlmService;
import com.ldj.service.ReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 报表服务实现
 * 仅统计已确认（CONFIRMED）交易；分类按一级聚合，占比 ratio 保留 4 位小数（0~1）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportServiceImpl implements ReportService {

    private final ReportMapper reportMapper;

    private final LlmService llmService;

    private final EncryptProperties encryptProperties;

    /** 趋势展示近几个月 */
    private static final int TREND_MONTHS = 6;

    @Override
    public MonthlyReport monthlyReport(Integer year, Integer month, Integer accountId) {
        return monthlyReport(CurrentHolder.getCurrentUserId(), year, month, accountId);
    }

    @Override
    public MonthlyReport monthlyReport(Integer userId, Integer year, Integer month, Integer accountId) {
        MonthlyReport report = new MonthlyReport();

        // 收支合计
        BigDecimal incomeTotal = reportMapper.sumIncome(userId, accountId, year, month);
        BigDecimal expenseTotal = reportMapper.sumExpense(userId, accountId, year, month);
        report.setIncomeTotal(incomeTotal == null ? BigDecimal.ZERO : incomeTotal);
        report.setExpenseTotal(expenseTotal == null ? BigDecimal.ZERO : expenseTotal);

        // 分类构成
        List<CategoryAmount> expenseByCategory = reportMapper.expenseByCategory(userId, accountId, year, month);
        List<CategoryAmount> incomeByCategory = reportMapper.incomeByCategory(userId, accountId, year, month);
        fillRatio(expenseByCategory, report.getExpenseTotal());
        fillRatio(incomeByCategory, report.getIncomeTotal());
        report.setExpenseByCategory(expenseByCategory);
        report.setIncomeByCategory(incomeByCategory);

        // 近月趋势（缺失月份补零）
        report.setMonthlyTrend(buildTrend(userId, accountId, year, month));

        return report;
    }

    @Override
    public List<Insight> insights(Integer year, Integer month, Integer accountId) {
        Integer userId = CurrentHolder.getCurrentUserId();
        List<Insight> result = new ArrayList<>();

        BigDecimal incomeTotal = reportMapper.sumIncome(userId, accountId, year, month);
        BigDecimal expenseTotal = reportMapper.sumExpense(userId, accountId, year, month);
        incomeTotal = incomeTotal == null ? BigDecimal.ZERO : incomeTotal;
        expenseTotal = expenseTotal == null ? BigDecimal.ZERO : expenseTotal;

        // 1. 入不敷出
        if (expenseTotal.compareTo(incomeTotal) > 0) {
            BigDecimal gap = expenseTotal.subtract(incomeTotal);
            Insight insight = new Insight();
            insight.setType("BALANCE_NEGATIVE");
            insight.setLevel("danger");
            insight.setTitle("本月入不敷出");
            insight.setDetail(String.format("支出 ¥%.2f 超出收入 ¥%.2f，超支 ¥%.2f，建议关注非必要开支。",
                    expenseTotal, incomeTotal, gap));
            result.add(insight);
        }

        // 2. 分类占比过高 / 环比上涨
        List<CategoryAmount> expenseByCategory = reportMapper.expenseByCategoryForMonth(userId, accountId, year, month);
        if (expenseByCategory != null && !expenseByCategory.isEmpty() && expenseTotal.compareTo(BigDecimal.ZERO) > 0) {
            // 上月数据（用于环比）
            LocalDate cur = LocalDate.of(year, month, 1);
            LocalDate prev = cur.minusMonths(1);
            List<CategoryAmount> prevExpense = reportMapper.expenseByCategoryForMonth(
                    userId, accountId, prev.getYear(), prev.getMonthValue());
            Map<Integer, BigDecimal> prevMap = prevExpense == null ? Map.of()
                    : prevExpense.stream().collect(Collectors.toMap(
                            CategoryAmount::getCategoryId, CategoryAmount::getAmount, (a, b) -> a));

            for (CategoryAmount item : expenseByCategory) {
                if (item.getAmount() == null || item.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                BigDecimal ratio = item.getAmount().divide(expenseTotal, 4, RoundingMode.HALF_UP);
                BigDecimal prevAmount = prevMap.get(item.getCategoryId());

                boolean highRatio = ratio.compareTo(new BigDecimal("0.30")) >= 0;
                boolean rising = prevAmount != null && prevAmount.compareTo(BigDecimal.ZERO) > 0
                        && item.getAmount().compareTo(prevAmount.multiply(new BigDecimal("1.20"))) > 0;

                if (highRatio || rising) {
                    Insight insight = new Insight();
                    insight.setType("CATEGORY_SPIKE");
                    insight.setLevel(highRatio ? "warning" : "info");
                    insight.setTitle(String.format("「%s」支出偏高", item.getName()));
                    StringBuilder detail = new StringBuilder();
                    detail.append(String.format("本月%s支出 ¥%.2f，占总支出的 %.0f%%",
                            item.getName(), item.getAmount(), ratio.multiply(new BigDecimal("100")).doubleValue()));
                    if (rising) {
                        detail.append(String.format("，较上月上涨 %.0f%%",
                                item.getAmount().divide(prevAmount, 4, RoundingMode.HALF_UP)
                                        .subtract(BigDecimal.ONE).multiply(new BigDecimal("100")).doubleValue()));
                    }
                    detail.append("，建议关注。");
                    insight.setDetail(detail.toString());
                    insight.setCategoryName(item.getName());
                    insight.setCategoryId(item.getCategoryId());
                    result.add(insight);
                }
            }
        }

        // 3. 高频商户（笔数多且金额高）
        List<MerchantStat> merchants = decryptMerchants(reportMapper.topMerchants(userId, accountId, year, month, 5));
        if (merchants != null) {
            for (MerchantStat m : merchants) {
                if (m.getCount() != null && m.getCount() >= 8 && m.getAmount() != null
                        && m.getAmount().compareTo(new BigDecimal("200")) > 0) {
                    Insight insight = new Insight();
                    insight.setType("MERCHANT");
                    insight.setLevel("info");
                    insight.setTitle(String.format("「%s」消费频繁", m.getName()));
                    insight.setDetail(String.format("本月在「%s」消费 %d 笔共 ¥%.2f，可能存在冲动消费，建议关注。",
                            m.getName(), m.getCount(), m.getAmount()));
                    result.add(insight);
                }
            }
        }

        // 无异常时给一条正向建议
        if (result.isEmpty()) {
            Insight insight = new Insight();
            insight.setType("NONE");
            insight.setLevel("info");
            insight.setTitle("本月收支健康");
            insight.setDetail("未发现明显异常，收入覆盖支出，继续保持良好的记账习惯。");
            result.add(insight);
        }

        return result;
    }

    @Override
    public LlmInsight llmInsight(Integer year, Integer month, Integer accountId) {
        Integer userId = CurrentHolder.getCurrentUserId();

        // 取月度汇总数据
        BigDecimal incomeTotal = reportMapper.sumIncome(userId, accountId, year, month);
        BigDecimal expenseTotal = reportMapper.sumExpense(userId, accountId, year, month);
        incomeTotal = incomeTotal == null ? BigDecimal.ZERO : incomeTotal;
        expenseTotal = expenseTotal == null ? BigDecimal.ZERO : expenseTotal;

        List<CategoryAmount> expenseByCategory = reportMapper.expenseByCategory(userId, accountId, year, month);
        List<CategoryAmount> incomeByCategory = reportMapper.incomeByCategory(userId, accountId, year, month);
        List<MerchantStat> merchants = decryptMerchants(reportMapper.topMerchants(userId, accountId, year, month, 5));

        // 拼接提示词
        String prompt = buildInsightPrompt(year, month, incomeTotal, expenseTotal, expenseByCategory, incomeByCategory, merchants);

        // 调大模型；失败降级到规则兜底
        Optional<String> llmResult = llmService.generateInsight(prompt);

        LlmInsight insight = new LlmInsight();
        if (llmResult.isPresent() && !llmResult.get().isBlank()) {
            insight.setContent(llmResult.get().trim());
            insight.setFromFallback(false);
        } else {
            insight.setContent(buildFallbackInsight(incomeTotal, expenseTotal, expenseByCategory, merchants));
            insight.setFromFallback(true);
        }
        return insight;
    }

    @Override
    public boolean streamInsight(Integer userId, Integer year, Integer month, Integer accountId, Consumer<String> onChunk) {
        // 取月度汇总数据
        BigDecimal incomeTotal = reportMapper.sumIncome(userId, accountId, year, month);
        BigDecimal expenseTotal = reportMapper.sumExpense(userId, accountId, year, month);
        incomeTotal = incomeTotal == null ? BigDecimal.ZERO : incomeTotal;
        expenseTotal = expenseTotal == null ? BigDecimal.ZERO : expenseTotal;

        List<CategoryAmount> expenseByCategory = reportMapper.expenseByCategory(userId, accountId, year, month);
        List<CategoryAmount> incomeByCategory = reportMapper.incomeByCategory(userId, accountId, year, month);
        List<MerchantStat> merchants = decryptMerchants(reportMapper.topMerchants(userId, accountId, year, month, 5));

        String prompt = buildInsightPrompt(year, month, incomeTotal, expenseTotal, expenseByCategory, incomeByCategory, merchants);

        Optional<String> llmResult = llmService.streamInsight(prompt, onChunk);

        // 大模型成功：增量已通过 onChunk 推送，直接返回
        if (llmResult.isPresent() && !llmResult.get().isBlank()) {
            return true;
        }

        // 失败降级：把规则兜底文案一次性推送（前端同样逐字展示）
        String fallback = buildFallbackInsight(incomeTotal, expenseTotal, expenseByCategory, merchants);
        onChunk.accept(fallback);
        return false;
    }

    /**
     * 拼接大模型提示词：把月度报表的汇总数据以结构化文本喂给模型，要求输出面向用户的消费洞察。
     */
    private String buildInsightPrompt(int year, int month, BigDecimal incomeTotal, BigDecimal expenseTotal,
                                      List<CategoryAmount> expenseByCategory, List<CategoryAmount> incomeByCategory,
                                      List<MerchantStat> merchants) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是一名专业的个人财务顾问。请根据以下用户 %d 年 %d 月的账单数据，生成一段简洁、友好、有洞察的消费分析（150 字以内），")
          .append("先总述收支情况，再指出最值得关注的 1-2 个消费特点，最后给出 1 条可执行的省钱建议。")
          .append("只输出洞察正文，不要任何标题、前缀或客套话。\n\n");
        String header = String.format(sb.toString(), year, month);

        StringBuilder data = new StringBuilder();
        data.append("【数据】\n");
        data.append(String.format("收入合计：¥%.2f\n", incomeTotal));
        data.append(String.format("支出合计：¥%.2f\n", expenseTotal));
        data.append(String.format("结余：¥%.2f\n", incomeTotal.subtract(expenseTotal)));

        data.append("支出构成：");
        if (expenseByCategory == null || expenseByCategory.isEmpty()) {
            data.append("无\n");
        } else {
            data.append("\n");
            for (CategoryAmount item : expenseByCategory) {
                if (item.getAmount() == null) continue;
                data.append(String.format("- %s：¥%.2f\n", item.getName(), item.getAmount()));
            }
        }

        data.append("收入构成：");
        if (incomeByCategory == null || incomeByCategory.isEmpty()) {
            data.append("无\n");
        } else {
            data.append("\n");
            for (CategoryAmount item : incomeByCategory) {
                if (item.getAmount() == null) continue;
                data.append(String.format("- %s：¥%.2f\n", item.getName(), item.getAmount()));
            }
        }

        data.append("高频商户：");
        if (merchants == null || merchants.isEmpty()) {
            data.append("无\n");
        } else {
            data.append("\n");
            for (MerchantStat m : merchants) {
                data.append(String.format("- %s：%d 笔，共 ¥%.2f\n",
                        m.getName(), m.getCount() == null ? 0 : m.getCount(),
                        m.getAmount() == null ? BigDecimal.ZERO : m.getAmount()));
            }
        }

        return header + data;
    }

    /**
     * LLM 不可用时的规则兜底文案：基于同样的月度数据用确定性规则拼接，保证前端永远有内容。
     */
    private String buildFallbackInsight(BigDecimal incomeTotal, BigDecimal expenseTotal,
                                        List<CategoryAmount> expenseByCategory, List<MerchantStat> merchants) {
        log.info("失败降级");
        StringBuilder sb = new StringBuilder();
        // 总述
        BigDecimal balance = incomeTotal.subtract(expenseTotal);
        if (balance.compareTo(BigDecimal.ZERO) >= 0) {
            sb.append(String.format("本月收入 ¥%.2f、支出 ¥%.2f，结余 ¥%.2f，收支状况良好。", incomeTotal, expenseTotal, balance));
        } else {
            sb.append(String.format("本月收入 ¥%.2f、支出 ¥%.2f，超支 ¥%.2f，需要留意支出节奏。",
                    incomeTotal, expenseTotal, balance.negate()));
        }

        // 支出特点：找出占比最高的分类
        if (expenseByCategory != null && !expenseByCategory.isEmpty() && expenseTotal.compareTo(BigDecimal.ZERO) > 0) {
            CategoryAmount top = expenseByCategory.stream()
                    .filter(c -> c.getAmount() != null)
                    .max(java.util.Comparator.comparing(CategoryAmount::getAmount))
                    .orElse(null);
            if (top != null && top.getAmount().compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal ratio = top.getAmount().divide(expenseTotal, 4, RoundingMode.HALF_UP);
                sb.append(String.format("其中「%s」支出占比最高，达 ¥%.2f（占 %.0f%%）。",
                        top.getName(), top.getAmount(), ratio.multiply(new BigDecimal("100")).doubleValue()));
            }
        }

        // 高频商户提醒
        if (merchants != null && !merchants.isEmpty()) {
            MerchantStat top = merchants.get(0);
            if (top.getCount() != null && top.getCount() >= 3) {
                sb.append(String.format("本月在「%s」消费 %d 笔，可关注是否存在非必要支出。",
                        top.getName(), top.getCount()));
            }
        }

        // 建议
        sb.append("建议：为高频分类设定月度预算上限，并定期复盘账单，优先控制占比最大的支出项。");
        return sb.toString();
    }

    /**
     * 解密商户 TopN 结果中的商户名。
     * topMerchants 的 SQL 按 counterparty_blind 分组，name 列返回的是该组的密文代表值，
     * 这里统一解密为明文，保证报表洞察/LLM 提示词里出现的是真实商户名。
     */
    private List<MerchantStat> decryptMerchants(List<MerchantStat> merchants) {
        if (merchants == null) {
            return null;
        }
        for (MerchantStat m : merchants) {
            if (m.getName() == null || m.getName().isEmpty()) {
                continue;
            }
            try {
                if (encryptProperties.isEnabled()) {
                    m.setName(AesGcmEncryptor.decrypt(m.getName(), encryptProperties.getKey()));
                }
                // 加密关闭时 name 本来就是明文（存量数据），无需处理
            } catch (Exception e) {
                // 单条解密失败（可能是未加密的存量明文）不影响整体，保留原值
                log.warn("商户名解密失败，保留原值：{}", e.getMessage());
            }
        }
        return merchants;
    }

    /**
     * 计算各分类占比（ratio = amount / total），总量为 0 时占比为 0
     */
    private void fillRatio(List<CategoryAmount> items, BigDecimal total) {        if (items == null) {            return;
        }
        boolean hasTotal = total != null && total.compareTo(BigDecimal.ZERO) > 0;
        for (CategoryAmount item : items) {
            if (item.getAmount() == null) {
                item.setAmount(BigDecimal.ZERO);
            }
            if (hasTotal && item.getAmount().compareTo(BigDecimal.ZERO) > 0) {
                item.setRatio(item.getAmount().divide(total, 4, RoundingMode.HALF_UP));
            } else {
                item.setRatio(BigDecimal.ZERO);
            }
        }
    }

    /**
     * 构建近 N 个月趋势，缺失月份补 0，保证前端折线图月份连续
     */
    private List<TrendPoint> buildTrend(Integer userId, Integer accountId, Integer year, Integer month) {
        List<TrendPoint> dbTrend = reportMapper.monthlyTrend(userId, accountId, year, month, TREND_MONTHS - 1);

        Map<String, TrendPoint> map = dbTrend.stream()
                .collect(Collectors.toMap(TrendPoint::getMonth, Function.identity(), (a, b) -> a));

        // 起始月份 = 当月往前推 (TREND_MONTHS - 1) 个月
        LocalDate start = LocalDate.of(year, month, 1).minusMonths(TREND_MONTHS - 1L);
        List<TrendPoint> result = new ArrayList<>(TREND_MONTHS);
        for (int i = 0; i < TREND_MONTHS; i++) {
            LocalDate d = start.plusMonths(i);
            String key = String.format("%04d-%02d", d.getYear(), d.getMonthValue());
            TrendPoint point = map.get(key);
            if (point == null) {
                point = new TrendPoint();
                point.setMonth(key);
                point.setIncome(BigDecimal.ZERO);
                point.setExpense(BigDecimal.ZERO);
            } else {
                if (point.getIncome() == null) {
                    point.setIncome(BigDecimal.ZERO);
                }
                if (point.getExpense() == null) {
                    point.setExpense(BigDecimal.ZERO);
                }
            }
            result.add(point);
        }
        return result;
    }
}
