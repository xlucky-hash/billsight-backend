package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.Result;
import com.ldj.pojo.ShareLink;
import com.ldj.pojo.ShareView;
import com.ldj.service.ShareService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 分享闭环接口。
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/share")
public class ShareController {

    private final ShareService shareService;

    /**
     * 创建分享链接（需登录）
     * POST /api/share/create
     * Body: { year, month, accountId?, title?, expireDays? }
     */
    @PostMapping("/create")
    public Result create(@RequestBody Map<String, Object> body) {
        Integer userId = CurrentHolder.getCurrentUserId();
        Integer year = (Integer) body.get("year");
        Integer month = (Integer) body.get("month");
        Integer accountId = (Integer) body.get("accountId");
        Integer expireDays = (Integer) body.get("expireDays");
        String title = (String) body.get("title");

        ShareLink link = shareService.create(userId, year, month, accountId, title, expireDays);
        return Result.success(Map.of(
                "token", link.getToken(),
                "expireAt", link.getExpireAt() == null ? "" : link.getExpireAt().toString(),
                "url", "/share/r/" + link.getToken()
        ));
    }

    /**
     * 访问分享链接（无需登录，只读）
     * GET /api/share/r/{token}
     */
    @GetMapping("/r/{token}")
    public Result view(@PathVariable("token") String token) {
        ShareView view = shareService.view(token);
        return Result.success(view);
    }

    /**
     * 我的分享列表（需登录）
     * GET /api/share/mine
     */
    @GetMapping("/mine")
    public Result mine() {
        Integer userId = CurrentHolder.getCurrentUserId();
        return Result.success(shareService.mine(userId));
    }

    /**
     * 撤销分享（需登录）
     * POST /api/share/revoke/{token}
     */
    @PostMapping("/revoke/{token}")
    public Result revoke(@PathVariable("token") String token) {
        Integer userId = CurrentHolder.getCurrentUserId();
        shareService.revoke(token, userId);
        return Result.success();
    }
}
