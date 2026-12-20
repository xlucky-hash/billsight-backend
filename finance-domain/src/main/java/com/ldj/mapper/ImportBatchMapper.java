package com.ldj.mapper;

import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.PageResult;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ImportBatchMapper {

    /** 创建批次（导入时写入初始 PARSING 状态） */
    int insertOne(ImportBatch importBatch);

    /** 按批次ID查询 */
    ImportBatch selectByBatchId(String batchId);

    /** 按批次ID更新状态与计数（异步解析完成后调用） */
    int updateStatus(ImportBatch importBatch);

    /** 分页查询当前用户批次列表 */
    List<ImportBatch> selectByUserId(Integer userId, String status, Integer offset, Integer pageSize);

    /** 统计当前用户批次总数 */
    long countByUserId(Integer userId, String status);

    List<ImportBatch> selectByPage(Integer userId, String status);
}
