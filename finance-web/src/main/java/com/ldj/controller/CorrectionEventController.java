package com.ldj.controller;

import com.ldj.mapper.CorrectionEventMapper;
import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.PageResult;
import com.ldj.pojo.Result;
import com.ldj.service.CorrectionEventService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/api/corrections")
@RequiredArgsConstructor
public class CorrectionEventController {

    private final CorrectionEventService correctionEventService;

    @GetMapping
    public Result selectCorrectionPage(PageResult pageResult)
    {
        log.info("分页查询：起始页{}，页数大小{}", pageResult.getPage(), pageResult.getPageSize());
        InfoOption<CorrectionEvent> result = correctionEventService.selectForPage(pageResult);
        return Result.success(result);
    }
}
