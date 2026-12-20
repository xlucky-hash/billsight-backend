package com.ldj.pojo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 分享页只读视图：对分享访问者返回的脱敏数据快照。
 * 不包含 userId、不包含逐笔明细，只保留月度汇总 + 分类构成。
 */
@Data
public class ShareView {

    /** 分享标题 */
    private String title;

    /** 报表年月 */
    private Integer year;
    private Integer month;

    /** 收入合计 */
    private BigDecimal incomeTotal;

    /** 支出合计 */
    private BigDecimal expenseTotal;

    /** 结余 */
    private BigDecimal balance;

    /** 支出构成 */
    private List<CategoryAmount> expenseByCategory;

    /** 收入构成 */
    private List<CategoryAmount> incomeByCategory;
}
