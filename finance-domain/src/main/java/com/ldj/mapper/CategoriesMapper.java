package com.ldj.mapper;

import com.ldj.pojo.CategoryDict;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CategoriesMapper {
    List<CategoryDict> selectCategories(@Param("userId") Integer userId,
                                        @Param("direction") String direction);

    /**
     * 按分类名查分类字典主键（分类名 → 分类ID 的权威映射，用于把贝叶斯/LLM 返回的分类名转成 txn.category_id）
     */
    @Select("select id from category where name = #{name} and status = 1 limit 1")
    Integer selectIdByName(@Param("name") String name);
}
