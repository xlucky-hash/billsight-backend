package com.ldj.service.impl;

import com.ldj.common.config.BillDedupProperties;
import com.ldj.common.utlis.CardLast4Utils;
import com.ldj.common.utlis.CrossSourceMatcher;
import com.ldj.config.EncryptProperties;
import com.ldj.utlis.AesGcmEncryptor;
import com.ldj.common.utlis.FileStorage;
import com.ldj.common.exception.BusinessException;
import com.ldj.mapper.AccountsMapper;
import com.ldj.mapper.RawRecordMapper;
import com.ldj.mapper.TxnMapper;
import com.ldj.pojo.Account;
import com.ldj.pojo.FetchContext;
import com.ldj.pojo.ImportBatch;
import com.ldj.pojo.RawRecord;
import com.ldj.pojo.Txn;
import com.ldj.service.BillImportService;
import com.ldj.service.BillSource;
import com.ldj.service.ClassificationService;
import com.ldj.service.ImportBatchService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillImportServiceImpl implements BillImportService {
    private final FileStorage fileStorage;
    private final TxnMapper txnMapper;
    private final RawRecordMapper rawRecordMapper;
    private final AccountsMapper accountsMapper;
    private final ObjectMapper objectMapper;
    private final ClassificationService classificationService;
    private final ImportBatchService importBatchService;
    /** 所有已注册的账单数据源（文件 / 支付宝 / 微信 ...） */
    private final List<BillSource> billSources;
    @Qualifier("classifyWorkerExecutor")
    private final Executor classifyWorkerExecutor;
    private final BillDedupProperties dedupProperties;
    private final EncryptProperties encryptProperties;

    // ==================== 兼容入口（旧方法名，内部委托） ====================

    @Async("classifyExecutor")
    @Override
    public void processImport(Integer userId, String objectKey, String batchId, ImportBatch importBatch) {
        String ext = objectKey.contains(".")
                ? objectKey.substring(objectKey.lastIndexOf("."))
                : "";
        FetchContext context = new FetchContext(userId, importBatch.getAccountId(), objectKey, ext, null, null);
        processBySource(userId, "FILE", context, batchId, importBatch);
    }

    @Async("classifyExecutor")
    @Override
    public void processOcrImport(Integer userId, String objectKey, String batchId, ImportBatch importBatch) {
        String ext = objectKey.contains(".")
                ? objectKey.substring(objectKey.lastIndexOf("."))
                : "";
        FetchContext context = new FetchContext(userId, importBatch.getAccountId(), objectKey, ext, null, null);
        processBySource(userId, "FILE", context, batchId, importBatch);
    }
    /**
     * 统一账单处理入口：按 sourceType 找到数据源 → 拉取账单 → 存原始数据 →
     * 异步分类 → 入库 → 更新批次状态。
     *
     * 文件导入、OCR、支付宝、微信等所有数据源都汇聚到这一条主流程，
     * 换数据源只影响「拉取」这一步，后续闭环完全复用。
     */
    @Async("classifyExecutor")
    @Override
    public void processBySource(Integer userId, String sourceType, FetchContext context,
                                String batchId, ImportBatch importBatch) {
        try {
            // 1. 找到对应数据源
            BillSource source = billSources.stream()
                    .filter(s -> s.sourceType().equals(sourceType))
                    .findFirst()
                    .orElseThrow(() -> new BusinessException("未找到数据源：" + sourceType));

            log.info("开始从数据源 [{}] 拉取账单，批次号：{}", sourceType, batchId);

            // 2. 拉取账单
            List<Txn> txns = source.fetch(context);
            if (txns == null || txns.isEmpty()) {
                log.warn("数据源 [{}] 未返回任何账单", sourceType);
                importBatch.setStatus("FAILED");
                importBatch.setTotalCount(0);
                importBatch.setSuccessCount(0);
                importBatch.setErrorMsg("数据源未返回有效账单");
                importBatchService.updateStatus(importBatch);
                return;
            }

            // 3. 预置归属字段 + 指纹 + 盲索引（判重依赖 userId 参与指纹计算，故提前到分类之前）
            Account importAccount = importBatch.getAccountId() == null
                    ? null : accountsMapper.selectById(importBatch.getAccountId());
            List<String> fingerprintList = new ArrayList<>(txns.size());
            for (Txn txn : txns) {
                txn.setUserId(userId);
                txn.setAccountId(importBatch.getAccountId());
                txn.setStatus("PENDING_REVIEW");
                txn.setBatchId(batchId);
                // 卡尾号回退：支付方式列缺失时，从所选账户名（如「工商银行信用卡(1234)」）提取
                if (txn.getCardLast4() == null && importAccount != null) {
                    txn.setCardLast4(CardLast4Utils.extractLast4(importAccount.getName()));
                }
                String fingerprint = buildDedupFingerprint(txn);
                txn.setDedupFingerprint(fingerprint);
                fingerprintList.add(fingerprint);
                // 商户名盲索引（HMAC-SHA256）：用于加密后的等值搜索
                if (encryptProperties.isEnabled()) {
                    txn.setCounterpartyBlind(AesGcmEncryptor.blindIndex(
                            txn.getCounterpartyEnc(), encryptProperties.getBlindKey()));
                }
            }

            // 4. 前置判重：先从库里查出已存在的指纹，过滤掉重复账单，仅对「新账单」执行分类
            Set<String> existingFingerprints = txnMapper.selectExitingFingerprint(userId, fingerprintList);
            List<Txn> newTxns = new ArrayList<>(txns.size());
            int duplicateCount = 0;
            if (existingFingerprints == null || existingFingerprints.isEmpty()) {
                // 库里无任何历史指纹，全部视为新账单，跳过逐条比对
                newTxns.addAll(txns);
            } else {
                for (Txn txn : txns) {
                    if (existingFingerprints.contains(txn.getDedupFingerprint())) {
                        duplicateCount++;
                    } else {
                        newTxns.add(txn);
                    }
                }
            }
            int sameSourceDuplicate = duplicateCount;

            // 4.1 跨源判重（信用卡同卡同额同向、时间相近、不同账户 → 同一笔，保留先入库的）
            int crossSourceDuplicate = filterCrossSourceDuplicates(newTxns);
            duplicateCount += crossSourceDuplicate;

            log.info("判重完成，批次号：{}，拉取 {} 条，同源重复 {} 条，跨源重复 {} 条，待分类 {} 条",
                    batchId, txns.size(), sameSourceDuplicate, crossSourceDuplicate, newTxns.size());

            // 5. 存储原始数据（留痕溯源，全量落盘，含重复记录）
            List<RawRecord> rawRecords = new ArrayList<>();
            for (Txn txn : txns) {
                RawRecord record = new RawRecord();
                record.setRawContent(txn.getTempRawRecord());
                String rawJson = objectMapper.writeValueAsString(txn.getTempRawRecord());
                record.setRawJson(rawJson);
                record.setUserId(userId);
                record.setBatchId(batchId);
                record.setRecordType(txn.getRecordType());
                record.setParseStatus("SUCCESS");
                record.setCreatedAt(txn.getCreatedAt());
                rawRecords.add(record);
            }
            rawRecordMapper.insert(rawRecords);

            // 6. 异步分类（仅对新账单，复用 CompletableFuture，不阻塞主线程）
            log.info("开始分类，共 {} 条账单", newTxns.size());
            List<CompletableFuture<Void>> futures = newTxns.stream()
                    .map(txn -> CompletableFuture.runAsync(() -> {
                        try {
                            classificationService.classify(txn);
                        } catch (Exception e) {
                            log.error("账单分类失败", e);
                        }
                    }, classifyWorkerExecutor))
                    .collect(Collectors.toList());

            // 等所有分类任务结束后再入库
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            // 7. 存库（仅新账单）
            if (!newTxns.isEmpty()) {
                txnMapper.insert(newTxns);
            }
            log.info("账单入库完成，批次号：{}，重复账单：{}条", batchId, duplicateCount);

            // 8. 更新批次状态
            importBatch.setFileObjectKey(context.getObjectKey());
            importBatch.setStatus("PENDING_REVIEW");
            importBatch.setTotalCount(txns.size());
            importBatch.setSuccessCount(newTxns.size());
            importBatch.setDuplicateCount(duplicateCount);
            importBatchService.updateStatus(importBatch);


        } catch (Exception e) {
            log.error("账单处理失败，批次号：{}", batchId, e);
            importBatch.setStatus("FAILED");
            importBatch.setTotalCount(0);
            importBatch.setSuccessCount(0);
            importBatch.setErrorMsg(friendlyErrorMsg(e));
            importBatchService.updateStatus(importBatch);
            throw new BusinessException("导入失败", e);
        }
    }

    /**
     * 把异常转换为面向用户的失败原因：业务异常直接透出中文文案；
     * 数据库约束、空指针等技术异常统一兜底为通用提示，避免把英文堆栈信息展示在前端。
     */
    private String friendlyErrorMsg(Exception e) {
        if (e instanceof BusinessException && e.getMessage() != null && !e.getMessage().isBlank()) {
            return e.getMessage();
        }
        return "导入失败：文件处理异常，请检查文件内容或稍后重试";
    }

    /**
     * 跨源判重：把 newTxns 中与已入库记录「同卡尾号 + 同金额 + 同方向 + 时间差≤24h + 不同账户」
     * 的交易判为同一笔并移除（保留先入库的那一条，通常是钱包侧商户名更准确的那条）。
     *
     * @return 被移除的跨源重复条数
     */
    private int filterCrossSourceDuplicates(List<Txn> newTxns) {
        if (newTxns == null || newTxns.isEmpty()) {
            return 0;
        }
        Set<String> cards = newTxns.stream()
                .map(Txn::getCardLast4)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (cards.isEmpty()) {
            return 0;
        }
        LocalDateTime min = null;
        LocalDateTime max = null;
        for (Txn t : newTxns) {
            if (t.getCardLast4() == null || t.getTxnTime() == null) {
                continue;
            }
            if (min == null || t.getTxnTime().isBefore(min)) {
                min = t.getTxnTime();
            }
            if (max == null || t.getTxnTime().isAfter(max)) {
                max = t.getTxnTime();
            }
        }
        if (min == null) {
            return 0;
        }
        List<Txn> candidates = txnMapper.selectCrossSourceCandidates(
                newTxns.get(0).getUserId(),
                cards,
                min.minusHours(CrossSourceMatcher.WINDOW_HOURS),
                max.plusHours(CrossSourceMatcher.WINDOW_HOURS));
        if (candidates == null || candidates.isEmpty()) {
            return 0;
        }
        Iterator<Txn> it = newTxns.iterator();
        int removed = 0;
        while (it.hasNext()) {
            Txn incoming = it.next();
            if (incoming.getCardLast4() == null || incoming.getTxnTime() == null) {
                continue;
            }
            Optional<Txn> hit = candidates.stream()
                    .filter(existing -> CrossSourceMatcher.isLikelySame(incoming, existing))
                    .findFirst();
            if (hit.isPresent()) {
                it.remove();
                removed++;
                log.info("跨源判重命中：卡尾号={}，金额={}，方向={}，时间={} 与已入库交易 id={}（账户 {}）判为同一笔，跳过",
                        incoming.getCardLast4(), incoming.getAmount(), incoming.getDirection(),
                        incoming.getTxnTime(), hit.get().getId(), hit.get().getAccountId());
            }
        }
        return removed;
    }

    // 指纹算法（HMAC-SHA256 盲索引：带密钥，防明文反向枚举）
    private String buildDedupFingerprint(Txn txn)
    {
        String raw = String.join("|",
                String.valueOf(txn.getUserId()),
                txn.getTxnTime() == null ? "" : txn.getTxnTime().toString(),
                txn.getAmount() == null ? "" : txn.getAmount().stripTrailingZeros().toPlainString(),
                txn.getDirection() == null ? "" : txn.getDirection(),
                txn.getCounterpartyEnc() == null ? "" : txn.getCounterpartyEnc()
        );
        try
        {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] keyBytes = dedupProperties.getHmacKey().getBytes(StandardCharsets.UTF_8);
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            byte[] hash = mac.doFinal(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("计算 HMAC 盲索引指纹失败", e);
        }
    }
}
