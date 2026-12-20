package com.ldj.service.impl;

import com.ldj.pojo.Txn;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OCR 字段语义归一化器（三层降级管线的第一层）。
 *
 * 解决核心痛点：OCR 返回的 KV 字段名不稳定（微信/支付宝/银行卡/不同商户
 * 的 key 各不相同），通过「递归压平 + 别名映射表」把千变万化的 JSON 归一化
 * 成标准字段，再填充到 {@link Txn}。新增一种账单截图，只需往别名表补一条别名，
 * 无需改动解析核心逻辑。
 */
@Slf4j
@Component
public class OcrFieldNormalizer {

    // ==================== 字段别名映射表（可扩展） ====================

    /** 金额：所有可能的 key 都归一成"金额" */
    private static final List<String> AMOUNT_KEYS = List.of(
            "金额", "总金额", "实付", "实付金额", "付款金额", "支付金额",
            "交易金额", "订单金额", "totalAmount", "amount", "实收", "收款金额",
            "付款", "总额"
    );

    /** 商户名：所有可能的 key 都归一成"商户名" */
    private static final List<String> MERCHANT_KEYS = List.of(
            "商户全称", "商户名称", "收款方", "收款人", "商家", "商家名称",
            "商品", "对方", "recipientName", "merchant", "payee", "对方账户",
            "收款账户", "商户"
    );

    /** 摘要：所有可能的 key 都归一成"摘要" */
    private static final List<String> SUMMARY_KEYS = List.of(
            "商品", "摘要", "备注", "商品说明", "交易说明", "description", "remark", "附言"
    );

    /** 支付时间 */
    private static final List<String> TIME_KEYS = List.of(
            "支付时间", "交易时间", "付款时间", "成交时间", "创建时间",
            "paymentTime", "transactionTime", "time", "日期"
    );

    /** 交易单号 */
    private static final List<String> ORDER_NO_KEYS = List.of(
            "交易单号", "商户单号", "订单号", "商户订单号", "流水号",
            "orderNo", "transactionId", "tradeNo", "单号"
    );

    /** 支付状态 */
    private static final List<String> STATUS_KEYS = List.of(
            "当前状态", "支付状态", "交易状态", "status", "支付结果"
    );

    /**
     * 时间格式（中文/横线/斜杠/纯数字 全覆盖）。
     * 采用宽松模式：月/日/时/分/秒均允许 1~2 位（兼容 OCR 常见的
     * "2026年12月7日08:16:26"、"2026-12-7 8:16:26" 等无前导零/无空格写法）。
     */
    private static final List<String> TIME_PATTERNS = List.of(
            "yyyy-M-d H:m:s",
            "yyyy-M-d H:m",
            "yyyy-M-dH:m:s",
            "yyyy-M-dH:m",
            "yyyy/M/d H:m:s",
            "yyyy/M/d H:m",
            "yyyy/M/dH:m:s",
            "yyyy/M/dH:m",
            "yyyy年M月d日 H:m:s",
            "yyyy年M月d日H:m:s",
            "yyyy年M月d日 H:m",
            "yyyy年M月d日H:m",
            "yyyy年M月d日",
            "yyyy-M-d",
            "yyyy/M/d",
            "yyyyMMdd HHmmss",
            "yyyyMMddHHmmss",
            "yyyyMMdd"
    );

    /**
     * 把 OCR 返回的 JSON 归一化成标准 Txn。
     *
     * @param root OCR 原始 JSON（任意嵌套结构）
     * @return 已填充标准字段的 Txn
     */
    public Txn normalize(JsonNode root) {
        // 1. 压平成 KV 键值对（递归遍历所有叶子字段）
        Map<String, String> kv = flatten(root);

        // 2. 按别名表提取标准字段
        Txn txn = new Txn();
        txn.setTempRecordJson(root.toString());

        txn.setCounterpartyEnc(findByAlias(kv, MERCHANT_KEYS));
        txn.setSummary(defaultBlank(findByAlias(kv, SUMMARY_KEYS)));

        String timeStr = findByAlias(kv, TIME_KEYS);
        if (timeStr != null && !timeStr.isBlank()) {
            txn.setTxnTime(parseTime(timeStr));
        }

        String amountStr = findByAlias(kv, AMOUNT_KEYS);
        if (amountStr != null && !amountStr.isBlank()) {
            setAmountAndDirection(txn, amountStr);
        } else {
            log.warn("[OCR归一化] 未能从 KV 中识别到金额字段，可用 key：{}", kv.keySet());
        }

        return txn;
    }

    /**
     * 递归压平 JSON：把任意深度的嵌套结构拍平成 Map&lt;叶子key, 字符串值&gt;。
     * 兼容：固定字段结构、subImages[].kvInfo.data 结构、其他未知嵌套。
     *
     * 实现要点：遍历时用「最后一个字段名」作为叶子节点的 key（因为 OCR 的
     * kvInfo.data 里字段名就是叶子层的 key），同时保留叶子节点的文本值。
     */
    public Map<String, String> flatten(JsonNode root) {
        Map<String, String> result = new LinkedHashMap<>();
        flattenInto(root, null, result);
        return result;
    }

    private void flattenInto(JsonNode node, String currentKey, Map<String, String> out) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isObject()) {
            // Jackson 3.x：用 properties() 返回 Set<Map.Entry<String, JsonNode>>
            for (Map.Entry<String, JsonNode> e : node.properties()) {
                flattenInto(e.getValue(), e.getKey(), out);
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                flattenInto(child, currentKey, out);
            }
        } else {
            // 叶子节点：文本值写入，key 用最近一次字段名
            if (currentKey != null) {
                out.put(currentKey, node.asText());
            }
        }
    }

    /**
     * 按别名表找值：先精确匹配，再「包含匹配」（key 包含别名 或 别名包含 key）。
     */
    private String findByAlias(Map<String, String> kv, List<String> aliases) {
        // 先精确匹配
        for (String alias : aliases) {
            if (kv.containsKey(alias)) {
                return kv.get(alias);
            }
        }
        // 再包含匹配
        for (Map.Entry<String, String> e : kv.entrySet()) {
            for (String alias : aliases) {
                if (e.getKey().contains(alias) || alias.contains(e.getKey())) {
                    return e.getValue();
                }
            }
        }
        return null;
    }

    /** 金额解析 + 方向推断 */
    private void setAmountAndDirection(Txn txn, String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        if (raw.startsWith("-")) {
            txn.setDirection("EXPENSE");
        } else if (raw.startsWith("+")) {
            txn.setDirection("INCOME");
        } else {
            txn.setDirection("EXPENSE");
        }
        String cleaned = raw
                .replace(",", "")
                .replace("¥", "")
                .replace("￥", "")
                .replace("$", "")
                .replace("-", "")
                .replace("+", "")
                .trim();
        try {
            BigDecimal amount = new BigDecimal(cleaned);
            if (amount.compareTo(BigDecimal.ZERO) > 0) {
                txn.setAmount(amount.setScale(2, java.math.RoundingMode.HALF_UP));
            }
        } catch (NumberFormatException e) {
            log.warn("[OCR归一化] 金额无法解析：{}", raw);
        }
    }

    /**
     * 解析 OCR 识别出的时间字符串（宽松兼容中英文、有无前导零、有无空格、全角符号）。
     * 统一在此实现，供规则归一化与 LLM 兜底两条链路共用，避免两处格式表漂移。
     */
    public static LocalDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim()
                .replace('：', ':')
                .replace('／', '/')
                .replace('　', ' ');
        for (String pattern : TIME_PATTERNS) {
            try {
                return LocalDateTime.parse(normalized, DateTimeFormatter.ofPattern(pattern));
            } catch (DateTimeParseException ignored) {
                // 尝试下一个格式
            }
        }
        log.warn("[OCR归一化] 时间无法解析：{}", value);
        return null;
    }

    private String defaultBlank(String s) {
        return s == null ? "" : s;
    }
}
