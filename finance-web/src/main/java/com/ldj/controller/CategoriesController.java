package com.ldj.controller;

import com.ldj.pojo.CategoryDict;
import com.ldj.pojo.Result;
import com.ldj.service.CategoriesService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Slf4j
@RestController
@RequestMapping("/api/categories")
public class CategoriesController {

    @Autowired
    private CategoriesService categoryService;

    @GetMapping
    public Result selectCategoryDict(String direction)
    {
        log.info("收支类型为：{}", direction);
        List<CategoryDict> categoriesDict = categoryService.selectCategoryDict(direction);
        return Result.success(categoriesDict);
    }
}
