package com.ldj.service.impl;

import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.CategoriesMapper;
import com.ldj.pojo.CategoryDict;
import com.ldj.service.CategoriesService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class CategoriesServiceImpl implements CategoriesService {
    @Autowired
    private CategoriesMapper categoryMapper;

    @Override
    public List<CategoryDict> selectCategoryDict(String direction) {
        Integer userId = CurrentHolder.getCurrentUserId();
        return categoryMapper.selectCategories(userId, direction);
    }
}
