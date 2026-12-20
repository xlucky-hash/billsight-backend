package com.ldj.controller;

import com.ldj.pojo.LoginInfo;
import com.ldj.pojo.Result;
import com.ldj.service.LoginService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RequestMapping("/api/auth")
@RestController
@RequiredArgsConstructor
public class LoginController {

    private final LoginService loginService;

    @PostMapping("/login")
    public Result login(@RequestBody LoginInfo loginInfo)
    {
        LoginInfo login = loginService.login(loginInfo);
        if(login == null)
            return Result.error("账户或密码错误");
        return Result.success(login);
    }
}
