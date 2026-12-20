package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.EvalReport;
import com.ldj.pojo.Result;
import com.ldj.service.EvalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 贝叶斯引擎离线评测：返回 Macro-F1 等可量化准确率指标（只读）
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/engine")
public class EvalController {

    private final EvalService evalService;

    /**
     * GET /api/engine/eval?fold=5
     */
    @GetMapping("/eval")
    public Result eval(@RequestParam(defaultValue = "5") Integer fold) {
        Integer userId = CurrentHolder.getCurrentUserId();
        log.info("贝叶斯离线评测，userId={}, fold={}", userId, fold);
        EvalReport report = evalService.evaluate(userId, fold);
        return Result.success(report);
    }
}
