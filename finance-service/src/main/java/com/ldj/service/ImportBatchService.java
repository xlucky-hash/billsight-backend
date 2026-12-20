package com.ldj.service;

import com.ldj.pojo.Confirm;
import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.PageResult;


public interface ImportBatchService {

    /** 创建批次（controller 层构建好实体后传入，Service 负责落库） */
    ImportBatch createBatch(ImportBatch importBatch);

    /** 查询批次（前端轮询用） */
    ImportBatch getByBatchId(String batchId);

    /** 更新批次状态与计数（异步解析完成后调用） */
    void updateStatus(ImportBatch importBatch);


    Confirm confirmAndUpdateCategory(String batchId, Confirm confirm);

    InfoOption<ImportBatch> selectForPage(PageResult pageResult);

    void retryImportBatch(ImportBatch importBatch);
}
