package com.ldj.financecommon;

import com.ldj.common.utlis.CrossSourceMatcher;
import com.ldj.pojo.Txn;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CrossSourceMatcher 单元测试：信用卡跨源同笔判定（同卡+同额+同向+不同账户+时间差≤24h）。
 */
class CrossSourceMatcherTest {

    private Txn txn(int accountId, String card, String amount, String direction, String time) {
        Txn t = new Txn();
        t.setAccountId(accountId);
        t.setCardLast4(card);
        t.setAmount(new BigDecimal(amount));
        t.setDirection(direction);
        t.setTxnTime(LocalDateTime.parse(time));
        return t;
    }

    @Test
    void sameCardSameAmountWithin24hDifferentAccountIsDuplicate() {
        // 微信账单 12-10 15:01 消费 15 元（招行信用卡 1234）
        Txn wallet = txn(3, "1234", "15.00", "EXPENSE", "2026-12-10T15:01:00");
        // 信用卡账单只显示日期 12-11 00:00（T+1 入账）
        Txn card = txn(2, "1234", "15.00", "EXPENSE", "2026-12-11T00:00:00");
        assertTrue(CrossSourceMatcher.isLikelySame(wallet, card));
    }

    @Test
    void differentCardOrAccountOrBeyondWindowOrDifferentAmountIsNotDuplicate() {
        Txn wallet = txn(3, "1234", "15.00", "EXPENSE", "2026-12-10T15:01:00");
        // 卡尾号不同
        assertFalse(CrossSourceMatcher.isLikelySame(wallet, txn(2, "5678", "15.00", "EXPENSE", "2026-12-10T15:00:00")));
        // 同账户只走逐字段指纹，不触发跨源判重
        assertFalse(CrossSourceMatcher.isLikelySame(wallet, txn(3, "1234", "15.00", "EXPENSE", "2026-12-10T15:00:00")));
        // 超出 24 小时窗口
        assertFalse(CrossSourceMatcher.isLikelySame(wallet, txn(2, "1234", "15.00", "EXPENSE", "2026-12-12T16:00:00")));
        // 金额不同
        assertFalse(CrossSourceMatcher.isLikelySame(wallet, txn(2, "1234", "16.00", "EXPENSE", "2026-12-10T15:00:00")));
        // 收支方向不同
        assertFalse(CrossSourceMatcher.isLikelySame(wallet, txn(2, "1234", "15.00", "INCOME", "2026-12-10T15:00:00")));
    }
}
