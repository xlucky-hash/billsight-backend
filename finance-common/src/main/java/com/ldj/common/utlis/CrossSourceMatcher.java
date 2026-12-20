package com.ldj.common.utlis;

import com.ldj.pojo.Txn;

import java.time.Duration;
import java.util.Objects;

/**
 * 跨源同笔判定（纯函数，便于单元测试）。
 *
 * <p>同一张信用卡的一笔消费，可能同时出现在「微信/支付宝账单」（支付方式=招商银行信用卡(1234)）
 * 与「信用卡账单/银行导出」（账户即该信用卡）中，但两边的交易时间（入账可能 T+1 / 只有日期）
 * 与交易对方文本（财付通/支付宝 vs 真实商户）不同，逐字段指纹无法命中。
 * 判定条件：同卡尾号 + 同金额 + 同方向 + 时间差 ≤ 24h + 不同账户。</p>
 */
public final class CrossSourceMatcher {

    private CrossSourceMatcher() {
    }

    /** 跨源时间容差（小时）：覆盖信用卡入账 T+1 与只精确到日期的导出 */
    public static final int WINDOW_HOURS = 24;

    public static boolean isLikelySame(Txn incoming, Txn existing) {
        if (incoming == null || existing == null) {
            return false;
        }
        if (incoming.getCardLast4() == null || existing.getCardLast4() == null
                || !incoming.getCardLast4().equals(existing.getCardLast4())) {
            return false;
        }
        if (incoming.getAmount() == null || existing.getAmount() == null
                || incoming.getAmount().compareTo(existing.getAmount()) != 0) {
            return false;
        }
        if (!Objects.equals(incoming.getDirection(), existing.getDirection())) {
            return false;
        }
        if (incoming.getAccountId() == null || existing.getAccountId() == null
                || incoming.getAccountId().equals(existing.getAccountId())) {
            return false;   // 同账户只走逐字段指纹；跨源必须是不同账户（钱包 vs 信用卡）
        }
        if (incoming.getTxnTime() == null || existing.getTxnTime() == null) {
            return false;
        }
        Duration diff = Duration.between(existing.getTxnTime(), incoming.getTxnTime()).abs();
        return diff.compareTo(Duration.ofHours(WINDOW_HOURS)) <= 0;
    }
}
