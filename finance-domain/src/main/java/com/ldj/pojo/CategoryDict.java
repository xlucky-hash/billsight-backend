package com.ldj.pojo;

import lombok.Data;

@Data
public class CategoryDict {
    private Integer id;
    /** 分类归属：0=系统内置(全局共享)，1=用户自定义 */
    private Integer scope;
    /** 归属用户ID：仅 scope=1 时有效 */
    private Integer userId;
    private Integer parentId;
    private String name;
    private String direction;
    private String icon;
    private Integer sort;
    private Integer builtin;
}
