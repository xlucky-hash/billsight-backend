package com.ldj.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ldj.config.EncryptProperties;
import com.ldj.common.exception.BusinessException;
import com.ldj.utlis.AesGcmEncryptor;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.BayesCategoryStatMapper;
import com.ldj.mapper.CorrectionEventMapper;
import com.ldj.mapper.TxnMapper;
import com.ldj.pojo.CategoryPageResult;
import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.Txn;
import com.ldj.service.BayesService;
import com.ldj.service.TxnService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class TxnServiceImpl implements TxnService {
    private final MatchMethod matchMethod;
    private final BayesService bayesService;
    private final TxnMapper txnMapper;
    private final BayesCategoryStatMapper bayesCategoryStatMapper;
    private final CorrectionEventMapper correctionEventMapper;
    private final EncryptProperties encryptProperties;

    @Override
    @Transactional(rollbackFor =  Exception.class)
    public Txn updateCategoryById(Integer id, Integer categoryId) {
        String text;
        Txn txn = txnMapper.selectById(id);
        String categoryName = bayesCategoryStatMapper.selectCategoryNameById(categoryId);
        if(txn == null)
        {
            throw new BusinessException("账单不存在");
        }

        // ★ 在插入本次修正事件「之前」，先查上一次修正事件，用于判断是否回滚旧学习
        CorrectionEvent lastCorrection = correctionEventMapper.selectLatestByTxnId(txn.getId());

        CorrectionEvent correction = new CorrectionEvent();
        correction.setFromCategoryId(txn.getCategoryId());
        correction.setFeature(txn.getCounterpartyEnc());
        correction.setUserId(txn.getUserId());
        correction.setTxnId(txn.getId());
        correction.setSource("PATCH");
        correction.setCreatedAt(LocalDateTime.now());
        correction.setToCategoryId(categoryId);
        txn.setCategoryId(categoryId);
        txn.setClassifySource("MANUAL");
        txn.setStatus("CONFIRMED");
        // ★ 标记该账单已被人工修正（corrected=1），供离线评测作为留出集
        txn.setCorrected(1);
        txnMapper.updateByTxn(txn);
        correctionEventMapper.insertData(correction);

        // 开始反哺用户规则
        if(categoryName != null)
        {
            text = (txn.getCounterpartyEnc() == null ? "" : txn.getCounterpartyEnc()) + (txn.getSummary() == null ? "" : txn.getSummary());
            try {
                // ★ 判断是否回滚：若上一次学到的分类 != 本次要改成的分类，说明上次学错了，先回滚
                if (lastCorrection != null && lastCorrection.getToCategoryId() != null
                        && !lastCorrection.getToCategoryId().equals(categoryId)) {
                    bayesService.rollback();
                    log.info("账单 {} 上次学到分类 {}，本次改为 {}，已回滚旧学习",
                            txn.getId(), lastCorrection.getToCategoryId(), categoryId);
                }

                matchMethod.trainUserRuleWeight(txn.getUserId(), text, categoryId);
                log.info("用户规则修改成功");

                bayesService.train(categoryName, text);
                log.info("贝叶斯模型已学习 [{}] -> {}", text, categoryName);
            } catch (Exception e) {
                log.error("反哺失败" + e);
            }
        }
        txn.setRuleUpdate(true);
        return txn;
    }

    @Override
    public InfoOption<Txn> selectByPage(CategoryPageResult categoryPageResult) {
        Integer userId = CurrentHolder.getCurrentUserId();
        // 商户名搜索：加密后 counterparty_enc 是密文，LIKE 失效；
        // 这里把 keyword 明文转为 HMAC 盲索引，SQL 里用 counterparty_blind 做等值匹配，
        // 同时保留明文 keywordText，用于 summary（商品说明）的模糊匹配。
        if (categoryPageResult.getKeyword() != null && !categoryPageResult.getKeyword().isEmpty()) {
            String plainKeyword = categoryPageResult.getKeyword();
            categoryPageResult.setKeywordText(plainKeyword);
            if (encryptProperties.isEnabled()) {
                categoryPageResult.setKeyword(
                        AesGcmEncryptor.blindIndex(plainKeyword, encryptProperties.getBlindKey()));
            }
        }
        PageHelper.startPage(categoryPageResult.getPage(), categoryPageResult.getPageSize());
        List<Txn> PageResult = txnMapper.selectByPage(categoryPageResult, userId);
        Page<Txn> result = (Page<Txn>)  PageResult;
        return new InfoOption<>(result.getTotal(), result.getResult());
    }

    @Override
    public Txn selectById(Integer id) {
        return txnMapper.selectById(id);
    }
}
