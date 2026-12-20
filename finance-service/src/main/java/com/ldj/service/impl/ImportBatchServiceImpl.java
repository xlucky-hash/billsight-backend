package com.ldj.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ldj.config.EncryptProperties;
import com.ldj.utlis.AesGcmEncryptor;
import com.ldj.common.utlis.BillParser;
import com.ldj.common.utlis.FileStorage;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.ImportBatchMapper;
import com.ldj.mapper.RawRecordMapper;
import com.ldj.mapper.TxnMapper;
import com.ldj.pojo.*;
import com.ldj.service.ClassificationService;
import com.ldj.service.ImportBatchService;
import com.ldj.service.TxnService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImportBatchServiceImpl implements ImportBatchService {

    private final ImportBatchMapper importBatchMapper;
    private final TxnMapper txnMapper;
    private final FileStorage fileStorage;
    private final TxnService txnService;
    private final List<BillParser> billParser;
    private final RawRecordMapper rawRecordMapper;
    private final ClassificationService classificationService;
    private final ObjectMapper objectMapper;
    @Qualifier("classifyWorkerExecutor")
    private final Executor classifyWorkerExecutor;
    private final EncryptProperties encryptProperties;


    @Override
    public ImportBatch createBatch(ImportBatch importBatch) {
        // 兜底：确保初始状态与计数正确
        if(importBatch.getStatus() == null) {
            importBatch.setStatus("PARSING");
        }
        if(importBatch.getTotalCount() == null) {
            importBatch.setTotalCount(0);
        }
        if(importBatch.getSuccessCount() == null) {
            importBatch.setSuccessCount(0);
        }
        importBatchMapper.insertOne(importBatch);
        log.info("创建导入批次：batchId={}, userId={}, sourceType={}",
                importBatch.getBatchId(), importBatch.getUserId(), importBatch.getSourceType());
        return importBatch;
    }

    @Override
    public ImportBatch getByBatchId(String batchId) {
        return importBatchMapper.selectByBatchId(batchId);
    }

    @Override
    public void updateStatus(ImportBatch importBatch) {
        importBatch.setUpdatedAt(LocalDateTime.now());
        importBatchMapper.updateStatus(importBatch);
        log.info("更新批次状态：batchId={}, status={}, totalCount={}", importBatch.getBatchId(), importBatch.getStatus(), importBatch.getTotalCount());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Confirm confirmAndUpdateCategory(String batchId, Confirm confirm) {
        List<Txn> txnList = txnMapper.selectByBatchId(batchId, "PENDING_REVIEW");
        // 拿到数据根据传递过来的id对应修改数据库中表的状态，如果传递过来了新的分类id值则同时更新id值
        // 1.可以先将里面传递过来的Txn实体类全部拿出来，然后过滤掉需要更改分类id的形成新的列表，然后更新状态
        // 1.1 在过滤掉不需要更新分类id形成新的类表，然后更新状态和分类id
        List<Txn> txnHasCategoryId = confirm.getCorrections().stream().filter(txn -> txn.getNewCategoryId() != null).peek(txn -> txn.setStatus("CONFIRMED")).toList();
        Set<Integer> hasCategory = txnHasCategoryId.stream().map(Txn::getId).collect(Collectors.toSet());
        List<Txn> confirmed = txnList.stream().filter(txn -> !hasCategory.contains(txn.getId())).peek(txn -> txn.setStatus("CONFIRMED")).toList();
        /*
        多线程跑，熟读快但是事务无法控制
        原因：事务是基于 ThreadLocal 绑定线程的
            Spring 的 @Transactional 不是魔法，它底层就一句话：事务被绑定在发起这个方法的那个线程的 ThreadLocal 里。@Transactional 的代理在方法开始时，从当前线程的 ThreadLocal 拿一个数据库连接、开启事务、把连接放进 ThreadLocal；方法结束时，从同一个线程的 ThreadLocal 取出连接提交/回滚。
        List<CompletableFuture<Void>> futures = txnHasCategoryId.stream()
                .map(txn -> CompletableFuture.runAsync(() -> {
                    // 如果手动修改的话需要反哺规则
                    txnService.updateCategoryById(txn.getId(), txn.getNewCategoryId());
                }, classifyExecutor))
                .toList();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
                */

        // 知识点
        // 想要知道方法是否需要事务控制，问自己如果第三或第二步失败，第一步已经写进去了会不会造成影响
        // 事务方法不要吞异常，要抛出去才可以回滚；只有"失败无所谓的旁路操作"（比如反哺）才 catch 吞掉
        for (Txn txn : txnHasCategoryId) {
            txnService.updateCategoryById(txn.getId(), txn.getNewCategoryId());
        }

        if(!confirmed.isEmpty())
        {
            txnMapper.updateByTxns(confirmed);
        }

        // 3.更新批次状态（只写确认时间与更新时间，绝不覆盖 created_at 创建时间）
        ImportBatch batch = txnMapper.selectBatchById(batchId);
        LocalDateTime now = LocalDateTime.now();
        batch.setUpdatedAt(now);
        batch.setConfirmedAt(now);
        batch.setStatus("CONFIRMED");
        txnMapper.updateBatchStatusById(batch);
        // 2.计算需要更新分类id的列表长度，这个就是修改和反哺的数量
        confirm.setConfirmed(txnList.size());
        confirm.setCorrected(txnHasCategoryId.size());
        confirm.setRulesUpdated(txnHasCategoryId.size());
        confirm.setDuplicateCount(batch.getDuplicateCount() == null ? 0 : batch.getDuplicateCount());
        return confirm;
    }

    @Override
    public InfoOption<ImportBatch> selectForPage(PageResult pageResult) {
        Integer userId = CurrentHolder.getCurrentUserId();
        // 设置分页操作
        PageHelper.startPage(pageResult.getPage(), pageResult.getPageSize());
        List<ImportBatch> result = importBatchMapper.selectByPage(userId,pageResult.getStatus());
        Page<ImportBatch> importBatchResult = (Page<ImportBatch>) result;
        return new InfoOption<ImportBatch>(importBatchResult.getTotal(), importBatchResult.getResult());
    }

    @Async("classifyExecutor")
    @Override
    public void retryImportBatch(ImportBatch importBatch) {
        try(InputStream inputStream = fileStorage.load(importBatch.getUserId(), importBatch.getFileObjectKey()))
        {
            // 4.取出sourceType和objectKey，再FileStorage中调用load获取IO流
            BillParser parse = billParser.stream().filter(parser -> parser.support(importBatch.getFileObjectKey())).findFirst().orElseThrow(() -> new RuntimeException("没有合适的解析器"));
            // 5.再用BillParser中的parse重新解析
            List<Txn> txnList = parse.parse(inputStream);
            List<RawRecord> rawRecords = new ArrayList<>();
            // 4.存储原始数据
            for (Txn txn : txnList) {
                RawRecord record = new RawRecord();
                record.setRawContent(txn.getTempRawRecord());
                String rawJson = objectMapper.writeValueAsString(txn.getTempRawRecord());
                record.setRawJson(rawJson);
                record.setUserId(importBatch.getUserId());
                record.setBatchId(importBatch.getBatchId());
                record.setRecordType(txn.getRecordType());
                record.setParseStatus("SUCCESS");
                record.setCreatedAt(txn.getCreatedAt());
                rawRecords.add(record);
            }
            rawRecordMapper.insert(rawRecords);

            log.info("进行分类");
            // 6.异步分类 并将原始数据和分类好的数据入库
            // 用异步线程去调用分类引擎
            // ★ 核心：使用 CompletableFuture 发起异步任务，主线程不阻塞！
            List<CompletableFuture<Void>> futures = txnList.stream()
                    .map(txn -> CompletableFuture.runAsync(() -> {
                        try {
                            txn.setUserId(importBatch.getUserId());
                            txn.setStatus("PENDING_REVIEW");
                            txn.setBatchId(importBatch.getBatchId());
                            txn.setAccountId(importBatch.getAccountId());
                            // 【重点】这里如果调用了 LlmService 去请求大模型，
                            // 线程会在这里等待 3 秒。但是！它不会卡死系统，
                            // 它只会占用线程池里的一个线程，其他线程依然在飞速处理别的账单。
                            classificationService.classify(txn);

                        } catch (Exception e) {
                            log.error("账单分类失败", e);
                        }
                    }, classifyWorkerExecutor))
                    .toList();

            // ★ 这行代码：等所有的分类任务（包括大模型的 3 秒等待）全部结束后，才继续往下走
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            // 商户名盲索引：加密后的等值搜索用
            if (encryptProperties.isEnabled()) {
                for (Txn txn : txnList) {
                    txn.setCounterpartyBlind(AesGcmEncryptor.blindIndex(
                            txn.getCounterpartyEnc(), encryptProperties.getBlindKey()));
                }
            }
            txnMapper.insert(txnList);
            log.info("存储数据");
            importBatch.setStatus("PENDING_REVIEW");
            importBatch.setTotalCount(txnList.size());
            importBatch.setSuccessCount(txnList.size());
            updateStatus(importBatch);
        }
        catch (Exception e)
        {
            // 失败：状态 → FAILED
            importBatch.setStatus("FAILED");
            importBatch.setErrorMsg(e.getMessage());
            updateStatus(importBatch);
        }
    }

}
