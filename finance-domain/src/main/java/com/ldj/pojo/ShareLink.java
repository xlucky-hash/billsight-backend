package com.ldj.pojo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 分享链接实体。
 * 对应表 share_link。
 */
@Data
public class ShareLink {

    private Integer id;

    /** 分享发起人用户ID */
    private Integer userId;

    /** 分享令牌（加密随机，不可枚举） */
    private String token;

    /** 分享类型：MONTHLY_REPORT=月度报表 */
    private String shareType;

    /** 报表年份 */
    private Integer year;

    /** 报表月份（1-12） */
    private Integer month;

    /** 账户ID（可空=全部账户） */
    private Integer accountId;

    /** 分享标题 */
    private String title;

    /** 过期时间（空=永久） */
    private LocalDateTime expireAt;

    /** 浏览次数 */
    private Integer viewCount;

    /** 状态：1=有效 0=已撤销 */
    private Integer status;

    /** 创建时间 */
    private LocalDateTime createdAt;
}
