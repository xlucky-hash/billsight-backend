package com.ldj.mapper;

import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.PageResult;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface CorrectionEventMapper {

    @Insert("insert into correction_event(user_id, txn_id, feature, from_category_id, to_category_id, source, created_at) " +
            "values(#{userId}, #{txnId}, #{feature}, #{fromCategoryId}, #{toCategoryId}, #{source}, #{createdAt})")
    void insertData(CorrectionEvent correctionEvent);

    @Select("select e.*, " +
            "cf.name as fromCategoryName, " +
            "ct.name as toCategoryName " +
            "from correction_event e " +
            "left join category cf on e.from_category_id = cf.id " +
            "left join category ct on e.to_category_id = ct.id " +
            "where e.user_id = #{userId}")
    List<CorrectionEvent> selectByPage(PageResult pageResult, Integer userId);

    /** 最近的修正事件（看板用，按时间倒序，限量） */
    @Select("select e.*, " +
            "cf.name as fromCategoryName, " +
            "ct.name as toCategoryName " +
            "from correction_event e " +
            "left join category cf on e.from_category_id = cf.id " +
            "left join category ct on e.to_category_id = ct.id " +
            "where e.user_id = #{userId} " +
            "order by e.created_at desc limit #{limit}")
    List<CorrectionEvent> selectRecent(@org.apache.ibatis.annotations.Param("userId") Integer userId,
                                       @org.apache.ibatis.annotations.Param("limit") int limit);

    /** 查某笔账单最近一次修正事件（用于判断"上次学到的分类"，决定是否回滚） */
    @Select("select * from correction_event where txn_id = #{txnId} " +
            "order by created_at desc limit 1")
    CorrectionEvent selectLatestByTxnId(@org.apache.ibatis.annotations.Param("txnId") Integer txnId);
}
