package com.ldj.mapper;

import com.ldj.pojo.UserRule;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface UserRuleMapper {
    @Select("select r.*, c.name as categoryName from user_rule r " +
            "left join category c on r.category_id = c.id " +
            "where r.user_id = #{userId}")
    List<UserRule> selectUserRule(Integer userId);

    @Delete("delete from user_rule where id = #{id}")
    void deleteById(Integer id);
}
