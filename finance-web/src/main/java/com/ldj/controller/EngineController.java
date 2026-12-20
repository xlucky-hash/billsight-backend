package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.EngineOverview;
import com.ldj.pojo.Result;
import com.ldj.service.EngineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能引擎看板：只读接口，用于展示「规则反哺 + 贝叶斯学习 + 修正闭环」的可视化证据
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/engine")
public class EngineController {

    private final EngineService engineService;

    /**
     * GET /api/engine/overview
     * 返回当前用户的引擎看板汇总数据
     */
    @GetMapping("/overview")
    public Result overview() {
        Integer userId = CurrentHolder.getCurrentUserId();
        log.info("查询智能引擎看板，userId={}", userId);
        EngineOverview overview = engineService.overview(userId);
        return Result.success(overview);
    }
}
