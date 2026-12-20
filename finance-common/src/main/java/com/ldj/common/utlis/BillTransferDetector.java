package com.ldj.common.utlis;

import java.util.List;

/**
 * 内部划转交易识别。
 *
 * <p>信用卡还款、花呗/借呗还款等属于「自己账户之间的资金转移」，不是消费支出；
 * 不剔除会导致同一笔消费被统计两次：钱包里记一笔「还款」支出，信用卡账单里又记一笔「消费」。
 * 只在结构化文本（交易类型 / 交易分类 / 商品说明）上匹配，不扫描支付方式列，
 * 避免把「用信用卡付款」的正常消费误过滤。</p>
 */
public final class BillTransferDetector {

    private BillTransferDetector() {
    }

    private static final List<String> TRANSFER_KEYWORDS = List.of(
            "信用卡还款", "还信用卡", "信用卡自动还款", "信用卡约定还款",
            "花呗还款", "借呗还款", "白条还款", "信用借还"
    );

    /** 任一文本命中内部划转关键词即返回 true（null 安全） */
    public static boolean isInternalTransfer(String... texts) {
        if (texts == null) {
            return false;
        }
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                continue;
            }
            for (String keyword : TRANSFER_KEYWORDS) {
                if (text.contains(keyword)) {
                    return true;
                }
            }
        }
        return false;
    }
}
