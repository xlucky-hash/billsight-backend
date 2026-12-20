package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.CategoryAmount;
import com.ldj.pojo.MonthlyReport;
import com.ldj.pojo.Result;
import com.ldj.service.ReportService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 报表与导出
 * 对应 API 文档 8.1 月度报表、8.2 导出月度报表
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/reports")
public class ReportController {

    private final ReportService reportService;

    /**
     * 8.1 月度报表
     * GET /api/reports/monthly?year=2026&month=11&accountId=2
     */
    @GetMapping("/monthly")
    public Result monthly(Integer year, Integer month, Integer accountId) {
        log.info("查询月度报表：year={}, month={}, accountId={}", year, month, accountId);
        if (year == null || month == null) {
            return Result.error("year 与 month 为必填参数");
        }
        MonthlyReport report = reportService.monthlyReport(year, month, accountId);
        return Result.success(report);
    }

    /**
     * 8.3 智能建议
     * GET /api/reports/insights?year=2026&month=11&accountId=2
     */
    @GetMapping("/insights")
    public Result insights(Integer year, Integer month, Integer accountId) {
        log.info("查询智能建议：year={}, month={}, accountId={}", year, month, accountId);
        if (year == null || month == null) {
            return Result.error("year 与 month 为必填参数");
        }
        return Result.success(reportService.insights(year, month, accountId));
    }

    /**
     * AI 消费洞察（大模型生成，失败时规则兜底）
     * GET /api/reports/llm-insight?year=2026&month=11&accountId=2
     */
    @GetMapping("/llm-insight")
    public Result llmInsight(Integer year, Integer month, Integer accountId) {
        log.info("查询 AI 消费洞察：year={}, month={}, accountId={}", year, month, accountId);
        if (year == null || month == null) {
            return Result.error("year 与 month 为必填参数");
        }
        return Result.success(reportService.llmInsight(year, month, accountId));
    }

    /**
     * AI 消费洞察（流式，SSE）
     * GET /api/reports/llm-insight/stream?year=2026&month=11&accountId=2
     *
     * <p>事件约定：
     * <ul>
     *     <li>data: {文本增量} —— 逐块推送大模型增量文本（fallback 时一次性推送完整文案）</li>
     *     <li>event: source data: {"fromFallback": false} —— 标记来源（真实模型 / 规则兜底）</li>
     *     <li>event: done data:  —— 结束标记</li>
     * </ul>
     */
    @GetMapping(value = "/llm-insight/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter llmInsightStream(Integer year, Integer month, Integer accountId) {
        log.info("流式查询 AI 消费洞察：year={}, month={}, accountId={}", year, month, accountId);
        SseEmitter emitter = new SseEmitter(0L);

        // 参数校验失败也走 SseEmitter，统一通过事件返回，避免前端 fetch 拿不到 JSON
        if (year == null || month == null) {
            safeSendError(emitter, "year 与 month 为必填参数");
            return emitter;
        }

        // ★ 在请求线程取出 userId 显式传递，避免异步线程里 ThreadLocal 丢失导致查空数据
        Integer userId = CurrentHolder.getCurrentUserId();

        // 在异步线程执行，避免占用 Servlet 容器线程
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                // streamInsight 返回 true=大模型成功、false=规则兜底；这里转成 fromFallback 语义
                boolean llmSucceeded = reportService.streamInsight(userId, year, month, accountId, chunk -> {
                    try {
                        emitter.send(SseEmitter.event().data(chunk, MediaType.TEXT_PLAIN));
                    } catch (IOException e) {
                        log.warn("[SSE] 推送洞察增量失败，客户端可能已断开: {}", e.getMessage());
                    }
                });
                boolean fromFallback = !llmSucceeded;
                // 流结束：推送来源标记 + 结束事件
                emitter.send(SseEmitter.event().name("source")
                        .data("{\"fromFallback\":" + fromFallback + "}", MediaType.APPLICATION_JSON));
                emitter.send(SseEmitter.event().name("done").data(""));
                emitter.complete();
            } catch (Exception e) {
                log.error("[SSE] 流式洞察异常: {}", e.getMessage());
                safeSendError(emitter, "洞察生成失败");
            }
        });

        return emitter;
    }

    /**
     * 统一通过 SSE 推送错误信息并关闭连接。
     */
    private void safeSendError(SseEmitter emitter, String msg) {
        try {
            emitter.send(SseEmitter.event().name("error").data(msg));
        } catch (IOException e) {
            log.warn("[SSE] 推送错误信息失败: {}", e.getMessage());
        } finally {
            emitter.complete();
        }
    }

    /**
     * 8.2 导出月度报表（Excel 流式下载）
     * GET /api/reports/monthly/export?year=2026&month=11&accountId=2
     */
    @GetMapping("/monthly/export")
    public void export(Integer year, Integer month, Integer accountId, HttpServletResponse response) throws IOException {
        log.info("导出月度报表：year={}, month={}, accountId={}", year, month, accountId);
        if (year == null || month == null) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"code\":0,\"msg\":\"year 与 month 为必填参数\"}");
            return;
        }

        MonthlyReport report = reportService.monthlyReport(year, month, accountId);

        String filename = String.format("report-%04d-%02d.xlsx", year, month);
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + filename + "\"; filename*=UTF-8''" + encoded);

        try (Workbook workbook = buildWorkbook(report, year, month)) {
            workbook.write(response.getOutputStream());
        }
    }

    /**
     * 构建 Excel 工作簿
     */
    private Workbook buildWorkbook(MonthlyReport report, int year, int month) {
        Workbook workbook = new XSSFWorkbook();

        // 通用样式
        CellStyle headerStyle = workbook.createCellStyle();
        Font headerFont = workbook.createFont();
        headerFont.setBold(true);
        headerStyle.setFont(headerFont);

        // 1. 概览 Sheet
        Sheet overview = workbook.createSheet("月度概览");
        Row title = overview.createRow(0);
        title.createCell(0).setCellValue(String.format("%04d-%02d 月度报表", year, month));

        Row incomeRow = overview.createRow(2);
        incomeRow.createCell(0).setCellValue("收入合计");
        incomeRow.createCell(1).setCellValue(report.getIncomeTotal() == null ? 0 : report.getIncomeTotal().doubleValue());

        Row expenseRow = overview.createRow(3);
        expenseRow.createCell(0).setCellValue("支出合计");
        expenseRow.createCell(1).setCellValue(report.getExpenseTotal() == null ? 0 : report.getExpenseTotal().doubleValue());

        Row balanceRow = overview.createRow(4);
        balanceRow.createCell(0).setCellValue("结余");
        double balance = (report.getIncomeTotal() == null ? 0 : report.getIncomeTotal().doubleValue())
                - (report.getExpenseTotal() == null ? 0 : report.getExpenseTotal().doubleValue());
        balanceRow.createCell(1).setCellValue(balance);

        // 2. 支出构成 Sheet
        fillCategorySheet(workbook, "支出构成", report.getExpenseByCategory());

        // 3. 收入构成 Sheet
        fillCategorySheet(workbook, "收入构成", report.getIncomeByCategory());

        // 4. 近月趋势 Sheet
        Sheet trendSheet = workbook.createSheet("近月趋势");
        Row trendHeader = trendSheet.createRow(0);
        String[] trendTitles = {"月份", "收入", "支出"};
        for (int i = 0; i < trendTitles.length; i++) {
            Cell cell = trendHeader.createCell(i);
            cell.setCellValue(trendTitles[i]);
            cell.setCellStyle(headerStyle);
        }
        if (report.getMonthlyTrend() != null) {
            int r = 1;
            for (com.ldj.pojo.TrendPoint point : report.getMonthlyTrend()) {
                Row row = trendSheet.createRow(r++);
                row.createCell(0).setCellValue(point.getMonth());
                row.createCell(1).setCellValue(point.getIncome() == null ? 0 : point.getIncome().doubleValue());
                row.createCell(2).setCellValue(point.getExpense() == null ? 0 : point.getExpense().doubleValue());
            }
        }

        return workbook;
    }

    /**
     * 填充分类构成 Sheet
     */
    private void fillCategorySheet(Workbook workbook, String sheetName, List<CategoryAmount> items) {
        Sheet sheet = workbook.createSheet(sheetName);
        Row header = sheet.createRow(0);
        String[] titles = {"分类", "金额", "占比"};
        for (int i = 0; i < titles.length; i++) {
            header.createCell(i).setCellValue(titles[i]);
        }
        if (items != null) {
            int r = 1;
            for (CategoryAmount item : items) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(item.getName() == null ? "" : item.getName());
                row.createCell(1).setCellValue(item.getAmount() == null ? 0 : item.getAmount().doubleValue());
                row.createCell(2).setCellValue(item.getRatio() == null ? 0 : item.getRatio().doubleValue());
            }
        }
    }
}
