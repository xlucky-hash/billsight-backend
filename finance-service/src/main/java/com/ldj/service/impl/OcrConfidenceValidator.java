package com.ldj.service.impl;

import com.ldj.pojo.OcrConfidence;
import com.ldj.pojo.Txn;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;

/**
 * OCR 识别结果可信度校验器（三层降级管线的第一层判定 + 第三层依据）。
 *
 * 职责：对归一化后的标准 Txn 字段做逐项校验打分，汇总出综合可信度，
 * 并标记可疑字段，供「低置信度转 LLM 兜底 / 人工复核」闭环使用。
 *
 * 设计原则：
 *   1. 校验规则纯本地、确定性、零外部依赖；
 *   2. 关键字段（金额）缺失或非法会显著拉低可信度；
 *   3. 输出结构化结果，前端可据此高亮可疑字段。
 */
@Slf4j
@Component
public class OcrConfidenceValidator {

    /** 可信度阈值：低于此值触发 LLM 兜底（第二层），LLM 后仍低于则标记人工复核 */
    public static final double RELIABLE_THRESHOLD = 0.7;

    /** 金额权重 */
    private static final double WEIGHT_AMOUNT = 0.40;
    /** 商户名权重 */
    private static final double WEIGHT_MERCHANT = 0.25;
    /** 时间权重 */
    private static final double WEIGHT_TIME = 0.20;

    /** 脏数据关键词：OCR 常把提示文案误识别为字段值 */
    private static final Set<String> DIRTY_KEYWORDS = Set.of(
            "可在", "请", "点击", "扫码", "退款", "详情", "展开", "更多", "查看", "立即", "前往"
    );

    /**
     * 对归一化后的 Txn 做可信度校验。
     *
     * 说明：只对「真实存在且已解析」的三个核心字段（金额/商户名/时间）打分，
     * 单号、状态字段 Txn 未持久化，不参与打分（避免白送分导致分数虚高）。
     *
     * @param txn 已由 {@link OcrFieldNormalizer} 填充的 Txn
     * @return 可信度评分结果
     */
    public OcrConfidence validate(Txn txn) {
        OcrConfidence result = new OcrConfidence();

        double earned = 0.0;
        double total = WEIGHT_AMOUNT + WEIGHT_MERCHANT + WEIGHT_TIME;

        // 金额（权重最高）
        if (validateAmount(txn, result)) {
            earned += WEIGHT_AMOUNT;
        }
        // 商户名
        if (validateMerchant(txn, result)) {
            earned += WEIGHT_MERCHANT;
        }
        // 时间
        if (validateTime(txn, result)) {
            earned += WEIGHT_TIME;
        }

        double score = total == 0 ? 0.0 : earned / total;
        result.setScore(Math.round(score * 100) / 100.0);
        result.setReliable(result.getScore() >= RELIABLE_THRESHOLD);
        result.setSummary(buildSummary(result));
        return result;
    }

    // ==================== 各字段校验 ====================

    private boolean validateAmount(Txn txn, OcrConfidence result) {
        BigDecimal amount = txn.getAmount();
        if (amount == null) {
            result.getFieldResults().put("金额", false);
            result.getSuspiciousFields().put("金额", "未能识别到金额");
            return false;
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            result.getFieldResults().put("金额", false);
            result.getSuspiciousFields().put("金额", "金额非法（<=0）：" + amount);
            return false;
        }
        if (amount.compareTo(new BigDecimal("1000000")) > 0) {
            result.getFieldResults().put("金额", false);
            result.getSuspiciousFields().put("金额", "金额异常（>100万）：" + amount);
            return false;
        }
        result.getFieldResults().put("金额", true);
        return true;
    }

    private boolean validateMerchant(Txn txn, OcrConfidence result) {
        String merchant = txn.getCounterpartyEnc();
        if (merchant == null || merchant.isBlank()) {
            result.getFieldResults().put("商户名", false);
            result.getSuspiciousFields().put("商户名", "未能识别到商户名");
            return false;
        }
        for (String dirty : DIRTY_KEYWORDS) {
            if (merchant.contains(dirty)) {
                result.getFieldResults().put("商户名", false);
                result.getSuspiciousFields().put("商户名", "商户名疑似脏数据：" + merchant);
                return false;
            }
        }
        // 乱码检测：OCR 常把屏幕状态栏时间/应用标题等混入商户名
        // 特征：含冒号+数字（如 "14:12Dut夕日"）、短且无中文语义、数字+字母+中文无序混排
        if (isGarbledMerchant(merchant)) {
            result.getFieldResults().put("商户名", false);
            result.getSuspiciousFields().put("商户名", "商户名疑似乱码：" + merchant);
            return false;
        }
        result.getFieldResults().put("商户名", true);
        return true;
    }

    /**
     * 判断商户名是否疑似乱码/识别污染。
     * 针对实测暴露的问题：OCR 把手机状态栏时间(14:12)和应用名混在一起识别成商户名。
     */
    private boolean isGarbledMerchant(String merchant) {
        if (merchant == null || merchant.isBlank()) {
            return true;
        }
        String s = merchant.trim();

        // 1. 含冒号且含数字（时间戳混入特征，如 "14:12Dut夕日"）
        if (s.contains(":") && s.matches(".*\\d.*")) {
            return true;
        }

        // 2. 纯数字、或数字+符号（商户名不该是纯数字）
        if (s.matches("[\\d\\s:：,.\\-+]+")) {
            return true;
        }

        // 3. 不含任何中文字符，且长度过短（<3）或含罕见乱码
        boolean hasChinese = s.matches(".*[\\u4e00-\\u9fa5].*");
        if (!hasChinese) {
            // 纯英文/数字/符号且过短，可能是碎片
            if (s.replaceAll("[a-zA-Z0-9\\s]", "").isEmpty() && s.length() < 4) {
                return true;
            }
        }

        // 4. 中英数字高度混排且长度偏长（如 "dP 全家便利店>"），疑似把 UI 元素混进来
        int digitCount = 0, letterCount = 0, chineseCount = 0;
        for (char c : s.toCharArray()) {
            if (Character.isDigit(c)) digitCount++;
            else if (Character.isLetter(c)) letterCount++;
            else if (c >= '\u4e00' && c <= '\u9fa5') chineseCount++;
        }
        if (chineseCount > 0 && letterCount > 0 && digitCount > 0 && s.length() > 10) {
            return true;
        }

        return false;
    }

    private boolean validateTime(Txn txn, OcrConfidence result) {
        LocalDateTime time = txn.getTxnTime();
        if (time == null) {
            result.getFieldResults().put("支付时间", false);
            result.getSuspiciousFields().put("支付时间", "未能识别到支付时间");
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (time.isAfter(now.plusDays(1))) {
            result.getFieldResults().put("支付时间", false);
            result.getSuspiciousFields().put("支付时间", "时间异常（未来时间）：" + time);
            return false;
        }
        if (time.isBefore(now.minusYears(1))) {
            result.getFieldResults().put("支付时间", false);
            result.getSuspiciousFields().put("支付时间", "时间异常（超过1年前）：" + time);
            return false;
        }
        result.getFieldResults().put("支付时间", true);
        return true;
    }

    private String buildSummary(OcrConfidence result) {
        StringBuilder sb = new StringBuilder();
        sb.append("可信度=").append(result.getScore());
        if (!result.isReliable()) {
            sb.append("（待兜底/人工复核）");
        }
        if (!result.getSuspiciousFields().isEmpty()) {
            sb.append("，可疑字段：").append(String.join("、", result.getSuspiciousFields().keySet()));
        }
        return sb.toString();
    }
}
