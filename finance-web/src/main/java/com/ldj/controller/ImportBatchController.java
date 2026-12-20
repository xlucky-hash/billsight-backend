package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.ImportBatchMapper;
import com.ldj.mapper.TxnMapper;
import com.ldj.pojo.*;
import com.ldj.service.ImportBatchService;
import com.ldj.service.TxnService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/import-batches")
@RequiredArgsConstructor
public class ImportBatchController {

    private final ImportBatchService importBatchService;
    private final TxnMapper txnMapper;
    private final ImportBatchMapper importBatchMapper;

    @GetMapping("/{batchId}")
    public Result getImportBatchInfo(@PathVariable("batchId") String batchId)
    {
        log.info("batchId:{}",batchId);
        ImportBatch byBatchId = importBatchService.getByBatchId(batchId);
        return Result.success(byBatchId);
    }

    @GetMapping("/{batchId}/records")
    public Result getTxnStatus(@PathVariable("batchId") String batchId , String status)
    {
        log.info("查询批次号为{}， 查询状态为{}", batchId, status);
        if(status == null) status = "PENDING_REVIEW";
        List<Txn> txnStatus = txnMapper.selectByBatchId(batchId, status);
        return Result.success(txnStatus);
    }

    @PostMapping("/{batchId}/confirm")
    public Result confirmBatch(@PathVariable("batchId") String batchId, @RequestBody Confirm confirm)
    {
        log.info("实体类参数为{}", confirm);
        Confirm confirmResult = importBatchService.confirmAndUpdateCategory(batchId,confirm);
        return Result.success(confirmResult);
    }

    @GetMapping
    public Result selectPage(PageResult pageResult)
    {
        log.info("分页查询");
        InfoOption<ImportBatch> importBatchInfoOption = importBatchService.selectForPage(pageResult);
        return Result.success(importBatchInfoOption);
    }

    @PostMapping("/{batchId}/retry")
    public Result retryImportBatch(@PathVariable("batchId") String batchId)
    {
        // 先判断是
        ImportBatch importBatch = importBatchMapper.selectByBatchId(batchId);
        if (importBatch == null) return Result.error("该批次暂无数据");
        if (!"FAILED".equals(importBatch.getStatus())) return Result.error("该状态无需重新解析");

        // 重置状态为 PARSING，清零计数
        importBatch.setStatus("PARSING");
        importBatch.setTotalCount(0);
        importBatch.setSuccessCount(0);
        importBatch.setErrorMsg(null);
        importBatchService.updateStatus(importBatch);

        // 触发后台重新解析
        importBatchService.retryImportBatch(importBatch);  // 这个方法 @Async，内部不返回有意义的值

        // 立即返回 PARSING 状态给前端轮询
        return Result.success(importBatch);
    }
}
