package com.ldj.service.aliPay;

import com.ldj.pojo.Txn;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Mock 账单数据生成工具：提供支付宝、微信两套模拟账单数据。
 *
 * 用途：比赛现场无支付平台企业资质/密钥时，用结构化 Mock 数据
 * 演示「API 对接 → 走完整闭环」的能力；真实数据源只需在门面类里替换实现。
 */
public final class MockBillSourceSupport {

    private MockBillSourceSupport() {
    }

    /** 模拟数据时间基准：以当前时间往前回溯，让账单时间看起来真实 */
    private static LocalDateTime daysAgo(int days, int hour, int minute) {
        return LocalDateTime.now().minusDays(days).withHour(hour).withMinute(minute).withSecond(0).withNano(0);
    }

    /** 构造一笔标准化交易 */
    private static Txn build(String counterparty, String amount, String direction,
                             String summary, LocalDateTime time) {
        Txn txn = new Txn();
        txn.setCounterpartyEnc(counterparty);
        txn.setAmount(new BigDecimal(amount).setScale(2, java.math.RoundingMode.HALF_UP));
        txn.setDirection(direction);
        txn.setSummary(summary);
        txn.setTxnTime(time);
        txn.setRecordType("API_JSON");
        // 原始数据留痕：模拟支付平台返回的结构化 JSON
        txn.setTempRawRecord(counterparty + "," + summary);
        txn.setTempRecordJson(
                "{\"counterparty\":\"" + counterparty + "\",\"amount\":\"" + amount
                        + "\",\"direction\":\"" + direction + "\",\"summary\":\"" + summary + "\"}");
        return txn;
    }

    /** 支付宝模拟账单 */
    public static List<Txn> mockAlipay() {
        return List.of(
                build("瑞幸咖啡", "29.00", "EXPENSE", "生椰拿铁", daysAgo(1, 9, 15)),
                build("美团外卖", "36.50", "EXPENSE", "午餐外卖", daysAgo(2, 12, 20)),
                build("滴滴出行", "24.00", "EXPENSE", "打车通勤", daysAgo(2, 8, 40)),
                build("盒马鲜生", "158.30", "EXPENSE", "生鲜采购", daysAgo(4, 18, 5)),
                build("中国移动", "100.00", "EXPENSE", "话费充值", daysAgo(5, 10, 0)),
                build("网易云音乐", "15.00", "EXPENSE", "会员续费", daysAgo(7, 20, 30)),
                build("淘宝", "268.00", "EXPENSE", "日用品采购", daysAgo(9, 21, 10)),
                build("工资入账", "15000.00", "INCOME", "月度工资", daysAgo(15, 9, 0))
        );
    }

    /** 微信模拟账单 */
    public static List<Txn> mockWechat() {
        return List.of(
                build("蜜雪冰城", "8.00", "EXPENSE", "柠檬水", daysAgo(1, 15, 20)),
                build("肯德基", "45.50", "EXPENSE", "晚餐", daysAgo(3, 19, 0)),
                build("地铁出行", "6.00", "EXPENSE", "通勤", daysAgo(4, 8, 30)),
                build("京东商城", "399.00", "EXPENSE", "家电", daysAgo(6, 22, 15)),
                build("国家电网", "120.00", "EXPENSE", "电费缴纳", daysAgo(8, 11, 0)),
                build("腾讯视频", "25.00", "EXPENSE", "会员续费", daysAgo(10, 21, 45)),
                build("红包收入", "200.00", "INCOME", "朋友转账", daysAgo(12, 14, 30))
        );
    }
}
