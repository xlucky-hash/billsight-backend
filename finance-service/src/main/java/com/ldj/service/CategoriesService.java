package com.ldj.service;

import com.ldj.pojo.CategoryDict;

import java.util.List;

public interface CategoriesService {
    List<CategoryDict> selectCategoryDict(String direction);
}
