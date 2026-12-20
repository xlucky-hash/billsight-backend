package com.ldj.mapper;

import com.ldj.pojo.BayesCategoryStat;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface BayesCategoryStatMapper {
    // 核心：存在则更新账单数和总词数，不存在则插入
    void insertOrUpdate(String categoryName, Integer addWords);

    @Select("SELECT * FROM bayes_category_stat")
    List<BayesCategoryStat> selectAll();

    @Select("select name category_name from category where id = #{categoryId}")
    String selectCategoryNameById(Integer categoryId);

    // 反向扣减：doc_count - 1，total_words - addWords（回滚用）
    void decrementDocCount(@org.apache.ibatis.annotations.Param("categoryName") String categoryName,
                           @org.apache.ibatis.annotations.Param("addWords") Integer addWords);
}
