package com.ldj.service;

import com.ldj.pojo.FetchContext;
import com.ldj.pojo.Txn;

import java.util.List;

/**
 * 账单数据源抽象：把「账单从哪来」和「账单怎么处理」彻底解耦。
 *
 * <p>文件导入、OCR、支付平台 API（支付宝/微信）都是本接口的不同实现。
 * 新增一个数据源只需实现本接口并注册为 Spring Bean，主流程零改动，
 * 这是「可插拔架构」的核心体现。</p>
 *
 * <p>说明：{@link #fetch} 返回的 Txn 只包含账单本身的信息
 * （对方、金额、方向、时间、摘要、原始数据），不含 userId / accountId / batchId，
 * 这些由 {@code BillImportServiceImpl} 统一填充，保证各数据源职责单一。</p>
 */
public interface BillSource {

    /**
     * 数据源类型标识，需与 {@code ImportBatch.sourceType} 取值对齐。
     * 常见取值：FILE / OCR / ALIPAY / WECHAT。
     */
    String sourceType();

    /**
     * 拉取账单，返回标准化 Txn 列表。
     *
     * @param context 拉取上下文（文件 key、时间区间、账户等），各实现按需取用
     */
    List<Txn> fetch(FetchContext context);
}
