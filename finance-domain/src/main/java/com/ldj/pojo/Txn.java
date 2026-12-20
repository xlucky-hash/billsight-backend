package com.ldj.pojo;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 交易账单实体类
 */
@Data
public class Txn {

    // ================== 核心业务字段 ==================
    @JsonAlias({"id", "txnId"})
    private Integer id;

    /** 用户ID (多租户隔离) */
    private Integer userId;

    /** 关联账户ID (比如是关联的哪张银行卡/支付宝) */
    private Integer accountId;

    /** 账户名称（非表字段，查询时 LEFT JOIN account 得到） */
    private String accountName;

    /** 交易时间 */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime txnTime;

    /** 交易金额 (金额明文存储，用于报表聚合计算) */
    private BigDecimal amount;

    /** 收支方向 (INCOME / EXPENSE) */
    private String direction;

    private String batchId;

    /**
     * ★ 交易对方（商户名）
     * 数据库真实字段名是 counterparty_enc，这里存的是加密后的字符串。
     * 如果你用了 JPA 的 AttributeConverter 或 MyBatis 的 TypeHandler，
     * 在查询出来赋值给这个字段时，应该自动解密。
     * 为了保证匹配逻辑能跑通，最好再提供一个只读的明文 getter。
     */
    private String counterpartyEnc;

    /**
     * 商户名盲索引（HMAC-SHA256 摘要，非表字段）。
     * 用于「完整商户名等值匹配」搜索，替代加密后无法执行的 LIKE 模糊搜索。
     * 由 service 层在写入/查询时通过 AesGcmEncryptor.blindIndex() 计算，
     * 不参与 MyBatis 自动映射（在 TxnMapper.xml 中显式赋值）。
     */
    private String counterpartyBlind;

    /**
     * 为了配合你之前的分类代码，加一个 merchant 的 get 方法。
     * 分类引擎里调用的 txn.getMerchant() 实际就是返回明文的交易对方。
     */
    public String getMerchant() {
        // 如果使用了加密框架，这里实际上已经是解密后的明文了
        return this.counterpartyEnc;
    }

    /** 商品说明/摘要 (如：午餐、打车；文件导入取「商品说明」列，OCR 取商品说明字段) */
    private String summary;

    /** 原始行号 (防止导入CSV时丢失行数追踪) */
    private Integer rawRecordId;


    // ================== 智能分类结果字段 ==================

    /**
     * 最终分类ID
     * (不管是通过规则、贝叶斯还是大模型算出来的，最终都存这个ID)
     */
    private Integer categoryId;

    /**
     * 最终分类名称（非表字段，查询时 LEFT JOIN category 得到）
     */
    private String categoryName;

    /**
     * 系统建议分类ID（校对页展示用，非表字段）
     * 待校对阶段即分类引擎写入 category_id 的结果，这里映射给前端 systemCategoryId
     */
    private Integer systemCategoryId;

    /**
     * 系统建议分类名称（非表字段，查询时 LEFT JOIN category 得到）
     */
    private String systemCategoryName;

    /**
     * 分类来源 (留痕溯源，核心考点)
     * RULE: 规则命中
     * NB: 朴素贝叶斯
     * LLM: 大模型兜底
     * DEFAULT: 终极降级(其他)
     * MANUAL: 用户手动修改
     */
    private String classifySource;

    /** 置信度 (0.0 ~ 1.0) */
    private Double confidence;

    /**
     * 低置信度时的 Top3 候选分类（JSON 字符串，非表字段映射由 select 时别名补齐）。
     * 格式：[{"category":"餐饮","probability":0.5}, ...]，probability 已归一化，三者之和 = 1。
     */
    private String candidatesJson;


    // ================== 状态控制字段 ==================

    /**
     * 账单状态
     * PENDING_REVIEW: 待校对 (刚导入进来)
     * CONFIRMED: 已确认 (用户在前端点了确认，或者没改直接确认)
     * IGNORED: 已忽略
     */
    private String status;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 更新时间 */
    private LocalDateTime updatedAt;

    // 记录导入类型
    private String recordType;

    // 原始数据
    private String tempRawRecord;

    private String tempRecordJson;

    // 反哺
    private boolean ruleUpdate;

    // 新的分类id
    private Integer newCategoryId;

    // 账单指纹
    private String dedupFingerprint;

    /** 原始交易类型文本（如「商户消费」「信用卡还款」，数据库列 txn_type_raw） */
    private String txnTypeRaw;

    /** 支付卡尾号（如 1234），从「支付方式/收付款方式」或账户名中的 (1234) 提取，用于信用卡跨源判重 */
    private String cardLast4;

    /**
     * 用户是否手动改过分类：0 否 / 1 是（数据库列 corrected）
     * 用于标记「人工修正过的账单」，作为离线评测的留出集
     */
    private Integer corrected;

    /**
     * OCR 识别可信度（0~1），由识别结果可信度校验器计算。
     * 用于「低置信度转人工复核」闭环（非表字段，暂不入库，前端展示用）。
     */
    private Double ocrConfidence;

    /**
     * OCR 可疑字段列表（JSON 字符串，如 ["金额","商户名"]）。
     * 供前端高亮可疑字段、引导人工复核（非表字段，暂不入库）。
     */
    private String ocrSuspiciousFields;
}