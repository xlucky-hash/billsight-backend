package com.ldj.mapper;

import com.ldj.pojo.CategoryPageResult;
import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.Txn;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Mapper
public interface TxnMapper {
    void insert(List<Txn> txn);

    @Insert("insert into txn(user_id,counterparty_enc,counterparty_blind, amount, txn_time, category_id, classify_source, confidence, batch_id, direction, status) values" +
            "(#{userId}, #{counterpartyEnc,typeHandler=com.ldj.config.EncryptedStringTypeHandler}, #{counterpartyBlind}, #{amount}, #{txnTime}, #{categoryId}, #{classifySource}, #{confidence}, #{batchId}, #{direction}, #{status})")
    void insertOne(Txn txn);

    // 走 XML resultMap（TxnResultMap），counterparty_enc 经 TypeHandler 自动解密
    Txn selectById(@Param("id") Integer id);

    @Update("update txn set category_id = #{categoryId}, status = #{status}, classify_source = #{classifySource}, corrected = #{corrected} where id = #{id}")
    void updateByTxn(Txn txn);

    void updateByTxns(List<Txn> txn);

    // 走 XML resultMap（TxnResultMap），counterparty_enc 经 TypeHandler 自动解密
    List<Txn> selectByBatchId(@Param("batchId") String batchId, @Param("status") String status);

    List<Txn> selectByPage(CategoryPageResult categoryPageResult, Integer userId);

    @Update("update import_batch set status = #{status}, updated_at = #{updatedAt}, confirmed_at = #{confirmedAt} where batch_id = #{batchId}")
    void updateBatchStatusById(ImportBatch batch);

    @Select("select * from import_batch where batch_id = #{batchId}")
    ImportBatch selectBatchById(String batchId);

    Set<String> selectExitingFingerprint(Integer userId, List<String> finggerprint);

    /**
     * 跨源判重候选查询：同用户、卡尾号在集合内、交易时间在 [begin, end] 内。
     */
    List<Txn> selectCrossSourceCandidates(@Param("userId") Integer userId,
                                          @Param("cardLast4s") Set<String> cardLast4s,
                                          @Param("begin") LocalDateTime begin,
                                          @Param("end") LocalDateTime end);
}
