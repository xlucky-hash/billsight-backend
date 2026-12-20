package com.ldj.controller;

import com.ldj.pojo.CategoryPageResult;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.Result;
import com.ldj.pojo.Txn;
import com.ldj.service.TxnService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/transactions")
public class TransactionsController {
    private final TxnService txnService;

    @GetMapping
    public Result selectByPage(CategoryPageResult categoryPageResult){
        log.info("开始分页查询交易表，开始页{}， 分页大小{}", categoryPageResult.getPage(), categoryPageResult.getPageSize());
        InfoOption<Txn> result = txnService.selectByPage(categoryPageResult);
        return Result.success(result);
    }

    @GetMapping("/{id}")
    public Result selectById(@PathVariable("id") Integer id)
    {
        log.info("根据Id查询，id为{}", id);
        Txn txn = txnService.selectById(id);
        return Result.success(txn);
    }


    @PatchMapping("/{id}/category")
    public Result updateCategory(@PathVariable("id") Integer id, @RequestBody Txn txn)
    {
        Txn txnResult = txnService.updateCategoryById(id, txn.getNewCategoryId());
        return Result.success(txnResult);
    }

}
