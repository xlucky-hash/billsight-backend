package com.ldj.mapper;

import com.ldj.pojo.CategoryAmount;
import com.ldj.pojo.TrendPoint;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.util.List;

/**
 * 报表查询 Mapper
 * 仅统计已确认（CONFIRMED）交易，分类按一级聚合（二级通过 COALESCE(c.parent_id, c.id) 上卷）
 */
@Mapper
public interface ReportMapper {

    /**
     * 指定月份收入合计
     */
    BigDecimal sumIncome(@Param("userId") Integer userId,
                         @Param("accountId") Integer accountId,
                         @Param("year") Integer year,
                         @Param("month") Integer month);

    /**
     * 指定月份支出合计
     */
    BigDecimal sumExpense(@Param("userId") Integer userId,
                          @Param("accountId") Integer accountId,
                          @Param("year") Integer year,
                          @Param("month") Integer month);

    /**
     * 指定月份支出构成（一级分类聚合）
     */
    List<CategoryAmount> expenseByCategory(@Param("userId") Integer userId,
                                           @Param("accountId") Integer accountId,
                                           @Param("year") Integer year,
                                           @Param("month") Integer month);

    /**
     * 指定月份收入构成（一级分类聚合）
     */
    List<CategoryAmount> incomeByCategory(@Param("userId") Integer userId,
                                          @Param("accountId") Integer accountId,
                                          @Param("year") Integer year,
                                          @Param("month") Integer month);

    /**
     * 近 N 个月收支趋势（含当月，按自然月倒序）
     */
    List<TrendPoint> monthlyTrend(@Param("userId") Integer userId,
                                  @Param("accountId") Integer accountId,
                                  @Param("year") Integer year,
                                  @Param("month") Integer month,
                                  @Param("months") Integer months);

    /**
     * 指定月份支出构成（一级分类聚合），用于与上月对比，取指定月份
     */
    List<CategoryAmount> expenseByCategoryForMonth(@Param("userId") Integer userId,
                                                   @Param("accountId") Integer accountId,
                                                   @Param("year") Integer year,
                                                   @Param("month") Integer month);

    /**
     * 指定月份支出商户 TopN（按金额聚合，用于「高频商户」建议）
     */
    List<com.ldj.pojo.MerchantStat> topMerchants(@Param("userId") Integer userId,
                                                 @Param("accountId") Integer accountId,
                                                 @Param("year") Integer year,
                                                 @Param("month") Integer month,
                                                 @Param("limit") Integer limit);
}
