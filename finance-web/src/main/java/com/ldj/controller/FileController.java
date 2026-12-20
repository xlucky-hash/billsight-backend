package com.ldj.controller;

import com.ldj.common.utlis.FileStorage;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.Result;
import com.ldj.service.BillImportService;
import com.ldj.service.ImportBatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RequestMapping("/api/files")
@RestController
@RequiredArgsConstructor
public class FileController {
    private final BillImportService billImportService;
    private final ImportBatchService importBatchService;
    private final FileStorage fileStorage;

    @PostMapping("/upload")
    public Result upload(MultipartFile file, Integer accountId) {
        Integer userId = CurrentHolder.getCurrentUserId();
        String fileName = file.getOriginalFilename();
        String batchId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);

        // 1. 根据文件后缀判断来源类型
        String sourceType;
        if (fileName.endsWith(".csv")) {
            sourceType = "CSV";
        } else if (fileName.endsWith(".xlsx") || fileName.endsWith(".xls")) {
            sourceType = "EXCEL";
        } else if (fileName.endsWith(".jpg") || fileName.endsWith(".png")) {
            sourceType = "OCR";
        } else {
            return Result.error("不支持该类型");
        }

        // 2. 在 controller 层构建 ImportBatch 实体，填入初始信息
        ImportBatch importBatch = new ImportBatch();
        importBatch.setUserId(userId);
        importBatch.setBatchId(batchId);
        importBatch.setAccountId(accountId);
        importBatch.setSourceType(sourceType);
        importBatch.setFileSize(file.getSize());
        importBatch.setStatus("PARSING");
        importBatchService.createBatch(importBatch);

        // 3. 在请求线程内同步落盘文件，拿到 objectKey。
        //    MultipartFile 是请求作用域的临时对象，请求结束后会被容器清理，
        //    若在异步线程里读取会抛 NoSuchFileException，故必须在此同步保存。
        String objectKey;
        try {
            objectKey = fileStorage.save(userId, file);
        } catch (Exception e) {
            importBatch.setStatus("FAILED");
            importBatch.setErrorMsg("文件保存失败：" + e.getMessage());
            importBatchService.updateStatus(importBatch);
            return Result.error("文件保存失败");
        }

        // 4. 异步解析（只传 objectKey，异步线程通过 fileStorage.load 读取内容）
        if ("OCR".equals(sourceType)) {
            billImportService.processOcrImport(userId, objectKey, batchId, importBatch);
        } else {
            billImportService.processImport(userId, objectKey, batchId, importBatch);
        }

        // 5. 立即返回 batchId 给前端轮询。
        //    注意：data 必须是 { batchId: "..." } 对象，前端 UploadResult 期望 result.batchId，
        //    若直接返回裸字符串，前端取不到 batchId 会卡在 PARSING 无法进入轮询。
        return Result.success(java.util.Map.of("batchId", batchId));
    }
}
