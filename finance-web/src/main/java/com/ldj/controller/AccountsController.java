package com.ldj.controller;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.Account;
import com.ldj.pojo.Result;
import com.ldj.service.AccountsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/accounts")
public class AccountsController {

    @Autowired
    private AccountsService accountsService;

    @GetMapping
    public Result accountsInfos(){
        log.info("查询该用户下所有账户");
        List<Account> accounts = accountsService.selectAccounts();
        return Result.success(accounts);
    }

    @PostMapping
    public Result saveAccounts(@RequestBody Account account){
        account.setUserId(CurrentHolder.getCurrentUserId());
        log.info("添加用户id为{}，新用户{}, 类型为{}", account.getUserId(), account.getName(), account.getType());
        accountsService.save(account);
        return Result.success();
    }

    @PutMapping
    public Result updateAccount(@RequestBody Account account)
    {
        log.info("更改账户ID{}", account.getId());
        accountsService.updateAccountInfo(account);
        return Result.success();
    }

    @DeleteMapping("/{id}")
    public Result deleteByid(@PathVariable("id") Integer id)
    {
        log.info("删除用户Id为{}", id);
        accountsService.deleteAccount(id);
        return Result.success();
    }

}
