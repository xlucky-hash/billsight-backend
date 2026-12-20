package com.ldj.pojo;

import lombok.Data;

/**
 * OCR 结构化兜底的标准字段（LLM 输出的契约格式）。
 *
 * 当规则归一化后字段不完整/不可信时，把 OCR 原始 JSON 交给大模型，
 * 由大模型「理解字段语义」后规整成这几个标准字段。
 * 该对象只作 LLM 返回结果的载体，最终仍会回填到 {@link Txn} 并再次校验。
 */
@Data
public class OcrStructuredField {

    /** 商户名（收款方/商家） */
    private String merchant;

    /** 金额（纯数字字符串，如 "35.00"，可带正负号） */
    private String amount;

    /** 支付时间（yyyy-MM-dd HH:mm:ss，或中文/斜杠格式） */
    private String paymentTime;

    /** 交易单号 */
    private String orderNo;

    /** 摘要/商品说明 */
    private String summary;

    /** 收支方向 INCOME / EXPENSE */
    private String direction;
}
