package com.ldj.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 拉取账单的上下文参数。
 *
 * 文件/OCR 数据源使用 objectKey + ext；支付平台 API 数据源使用 begin/end 时间区间。
 * 各数据源按需取用，未用到的字段为 null。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FetchContext {

    /** 当前用户 ID（多租户隔离，主流程填充） */
    private Integer userId;

    /** 关联账户 ID（主流程填充） */
    private Integer accountId;

    /** 已落盘文件的 objectKey（文件/OCR 数据源使用） */
    private String objectKey;

    /** 文件后缀（用于选择解析器，如 .csv / .xlsx / .png） */
    private String ext;

    /** 账单开始时间（支付平台 API 数据源使用） */
    private LocalDateTime begin;

    /** 账单结束时间（支付平台 API 数据源使用） */
    private LocalDateTime end;
}
