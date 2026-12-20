package com.ldj.pojo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImportBatch {
    private Integer id;
    private String batchId;
    private Integer accountId;
    private Integer userId;
    private String sourceType;
    private String fileObjectKey;
    private String storageType;
    private Long fileSize;
    private String status;
    private Integer totalCount;
    private Integer successCount;
    private String errorMsg;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime confirmedAt;
    private Integer duplicateCount;
}
