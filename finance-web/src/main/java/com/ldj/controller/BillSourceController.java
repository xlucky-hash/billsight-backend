package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.FetchContext;
import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.Result;
import com.ldj.service.BillImportService;
import com.ldj.service.ImportBatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 账单数据源控制器：提供「数据源列表」与「从数据源拉取账单」两个接口。
 *
 * <p>「拉取」接口复用与文件上传完全一致的闭环（建批次 → 异步处理 → 前端轮询），
 * 支付宝/微信等 API 数据源与文件导入走同一条主流程，体现架构可插拔。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/bill-source")
@RequiredArgsConstructor
public class BillSourceController {

    private final BillImportService billImportService;
    private final ImportBatchService importBatchService;

    /**
     * 列出可用的账单数据源。
     */
    @GetMapping("/list")
    public Result listSources() {
        return Result.success(List.of(
                Map.of("type", "FILE", "name", "文件/截图导入", "desc", "上传 CSV / Excel / 图片"),
                Map.of("type", "ALIPAY", "name", "支付宝账单", "desc", "线上演示走沙箱/模拟通道；真机开启扫码通道后可真人扫码采集"),
                Map.of("type", "WECHAT", "name", "微信账单", "desc", "微信支付商户号需企业资质，当前为模拟数据")
        ));
    }

    /**
     * 从指定数据源拉取账单（走完整闭环）。
     *
     * @param sourceType 数据源类型：ALIPAY / WECHAT
     * @param accountId  关联账户
     * @param begin      账单开始时间（可选，yyyy-MM-dd）
     * @param end        账单结束时间（可选，yyyy-MM-dd）
     */
    @PostMapping("/{sourceType}/fetch")
    public Result fetch(@PathVariable("sourceType") String sourceType,
                        @RequestParam(value = "accountId", required = false) Integer accountId,
                        @RequestParam(value = "begin", required = false) String begin,
                        @RequestParam(value = "end", required = false) String end) {
        Integer userId = CurrentHolder.getCurrentUserId();

        // 仅支持 API 类数据源（文件导入走 /api/files/upload）
        if (!"ALIPAY".equals(sourceType) && !"WECHAT".equals(sourceType)) {
            return Result.error("不支持的数据源：" + sourceType);
        }
        if (accountId == null) {
            return Result.error("请选择关联账户");
        }

        // 1. 构建批次
        String batchId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        ImportBatch importBatch = new ImportBatch();
        importBatch.setUserId(userId);
        importBatch.setBatchId(batchId);
        importBatch.setAccountId(accountId);
        importBatch.setSourceType(sourceType);
        importBatch.setStatus("PARSING");
        importBatchService.createBatch(importBatch);

        // 2. 构建拉取上下文（解析时间区间）
        FetchContext context = new FetchContext();
        context.setUserId(userId);
        context.setAccountId(accountId);
        context.setBegin(parseTime(begin));
        context.setEnd(parseTime(end));

        // 3. 异步处理（拉取 → 分类 → 入库），复用统一入口
        billImportService.processBySource(userId, sourceType, context, batchId, importBatch);

        // 4. 立即返回 batchId 给前端轮询
        return Result.success(Map.of("batchId", batchId));
    }

    private LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value + " 00:00:00",
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        } catch (Exception e) {
            log.warn("时间格式无法解析：{}", value);
            return null;
        }
    }
}
