package com.ldj.common.utlis;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 卡尾号提取：从「支付方式 / 收付款方式」或账户名中提取 4 位尾号。
 * 例：招商银行信用卡(1234)、平安银行储蓄卡（7855）、尾号1234 → 1234。
 */
public final class CardLast4Utils {

    private CardLast4Utils() {
    }

    private static final Pattern BRACKET_LAST4 = Pattern.compile("[（(](\\d{4})[）)]");
    private static final Pattern WEIHAO_LAST4 = Pattern.compile("尾号(\\d{4})");

    public static String extractLast4(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        Matcher m = BRACKET_LAST4.matcher(text);
        if (m.find()) {
            return m.group(1);
        }
        m = WEIHAO_LAST4.matcher(text);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }
}
