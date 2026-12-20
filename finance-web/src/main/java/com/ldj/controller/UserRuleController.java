package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.Result;
import com.ldj.pojo.UserRule;
import com.ldj.service.UserRuleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/user-rules")
@RequiredArgsConstructor
public class UserRuleController {
    private final UserRuleService userRuleService;

    @GetMapping
    public Result selectUserRule()
    {
        Integer userId = CurrentHolder.getCurrentUserId();
        log.info("当前用户id{}", userId);
        List<UserRule> rules = userRuleService.selectUserRules(userId);
        return Result.success(rules);
    }

    @DeleteMapping("/{id}")
    public Result deleteRuleById(@PathVariable("id") Integer id)
    {
        log.info("当前用户Id为：{}", id);
        userRuleService.deleteById(id);
        return Result.success();
    }

}
