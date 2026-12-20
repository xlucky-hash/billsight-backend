package com.ldj.service;

import com.ldj.pojo.FetchContext;
import com.ldj.pojo.ImportBatch;

public interface BillImportService {
    void processImport(Integer userId, String objectKey, String batchId, ImportBatch importBatch);
    void processOcrImport(Integer userId, String objectKey, String batchId, ImportBatch importBatch);

    /**
     * 统一账单处理入口：按 sourceType 找到数据源拉取账单并走完整闭环。
     * 文件/OCR/支付宝/微信等数据源都汇聚到这一条主流程。
     */
    void processBySource(Integer userId, String sourceType, FetchContext context,
                         String batchId, ImportBatch importBatch);
}
