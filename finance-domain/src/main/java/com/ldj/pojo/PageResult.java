package com.ldj.pojo;

import lombok.Data;

@Data
public class PageResult {
    private String status;
    private Integer page = 1;
    private Integer pageSize = 10;
}
