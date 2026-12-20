package com.ldj.pojo;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

@Data
public class CategoryPageResult {
    private Integer categoryId;
    private Integer accountId;
    private String direction;
    private String keyword;
    /** 搜索词明文：用于商品说明/明文字段的模糊匹配（keyword 在加密开启时为盲索引） */
    private String keywordText;
    private Integer page = 1;
    private Integer pageSize = 10;
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate begin;
    @DateTimeFormat(pattern = "yyyy-MM-dd")
    private LocalDate end;
}
