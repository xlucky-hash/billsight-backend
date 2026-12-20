package com.ldj.service;

import com.ldj.pojo.ShareLink;
import com.ldj.pojo.ShareView;

import java.util.List;

public interface ShareService {

    /**
     * 创建分享链接
     *
     * @param userId      分享发起人
     * @param year        报表年份
     * @param month       报表月份（1-12）
     * @param accountId   账户ID（可空）
     * @param title       分享标题（可空，空则用默认标题）
     * @param expireDays  有效天数（可空，空或<=0=永久）
     */
    ShareLink create(Integer userId, Integer year, Integer month, Integer accountId,
                     String title, Integer expireDays);

    /**
     * 访问分享链接：校验有效性 + 返回脱敏快照
     */
    ShareView view(String token);

    /**
     * 我的分享列表
     */
    List<ShareLink> mine(Integer userId);

    /**
     * 撤销分享
     */
    void revoke(String token, Integer userId);
}
