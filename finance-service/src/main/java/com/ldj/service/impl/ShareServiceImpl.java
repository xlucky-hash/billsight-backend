package com.ldj.service.impl;

import com.ldj.common.exception.BusinessException;
import com.ldj.mapper.ShareLinkMapper;
import com.ldj.pojo.MonthlyReport;
import com.ldj.pojo.ShareLink;
import com.ldj.pojo.ShareView;
import com.ldj.service.ReportService;
import com.ldj.service.ShareService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

/**
 * 分享闭环服务实现。
 *
 * <p>核心安全设计：</p>
 * <ul>
 *   <li>token 用 SecureRandom 生成 32 字节随机数再 Base64URL 编码，不可枚举；</li>
 *   <li>分享访问无需登录，但返回的是「脱敏快照」，不含 userId、不含逐笔明细、不含 AI 洞察；</li>
 *   <li>支持有效期与撤销，体现数据主权。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShareServiceImpl implements ShareService {

    private final ShareLinkMapper shareLinkMapper;
    private final ReportService reportService;

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    @Override
    public ShareLink create(Integer userId, Integer year, Integer month, Integer accountId,
                            String title, Integer expireDays) {
        if (year == null || month == null) {
            throw new BusinessException("year 与 month 为必填参数");
        }
        if (month < 1 || month > 12) {
            throw new BusinessException("month 取值范围为 1-12");
        }

        ShareLink link = new ShareLink();
        link.setUserId(userId);
        link.setToken(generateToken());
        link.setShareType("MONTHLY_REPORT");
        link.setYear(year);
        link.setMonth(month);
        link.setAccountId(accountId);
        link.setTitle(title == null || title.isBlank()
                ? String.format("%04d年%02d月消费报表", year, month) : title);
        link.setStatus(1);
        link.setViewCount(0);

        // 有效期：空或 <=0 = 永久；否则 now + expireDays 天
        if (expireDays != null && expireDays > 0) {
            link.setExpireAt(LocalDateTime.now().plusDays(expireDays));
        }

        shareLinkMapper.insert(link);
        log.info("创建分享链接：userId={}, token={}, {}年{}月", userId, link.getToken(), year, month);
        return link;
    }

    @Override
    public ShareView view(String token) {
        ShareLink link = shareLinkMapper.selectByToken(token);
        // 1. 不存在
        if (link == null) {
            throw new BusinessException("分享链接不存在或已被删除");
        }
        // 2. 已撤销
        if (link.getStatus() == null || link.getStatus() != 1) {
            throw new BusinessException("分享链接已被撤销");
        }
        // 3. 已过期
        if (link.getExpireAt() != null && link.getExpireAt().isBefore(LocalDateTime.now())) {
            throw new BusinessException("分享链接已过期");
        }

        // 4. 浏览次数 +1（失败不影响查看）
        try {
            shareLinkMapper.incrementViewCount(token);
        } catch (Exception e) {
            log.warn("分享浏览次数累加失败：{}", e.getMessage());
        }

        // 5. 组装脱敏快照
        return buildView(link);
    }

    @Override
    public List<ShareLink> mine(Integer userId) {
        return shareLinkMapper.selectMine(userId);
    }

    @Override
    public void revoke(String token, Integer userId) {
        shareLinkMapper.revoke(token, userId);
        log.info("撤销分享：userId={}, token={}", userId, token);
    }

    // ==================== 内部方法 ====================

    /** 生成不可枚举的分享令牌 */
    private String generateToken() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 组装脱敏分享快照 */
    private ShareView buildView(ShareLink link) {
        ShareView view = new ShareView();
        view.setTitle(link.getTitle());
        view.setYear(link.getYear());
        view.setMonth(link.getMonth());

        // 用分享发起人的 userId 查报表（分享访问无登录态，不能依赖 ThreadLocal）
        MonthlyReport report = reportService.monthlyReport(
                link.getUserId(), link.getYear(), link.getMonth(), link.getAccountId());

        view.setIncomeTotal(report.getIncomeTotal() == null ? BigDecimal.ZERO : report.getIncomeTotal());
        view.setExpenseTotal(report.getExpenseTotal() == null ? BigDecimal.ZERO : report.getExpenseTotal());
        view.setBalance(view.getIncomeTotal().subtract(view.getExpenseTotal()));
        view.setExpenseByCategory(report.getExpenseByCategory());
        view.setIncomeByCategory(report.getIncomeByCategory());

        return view;
    }
}
