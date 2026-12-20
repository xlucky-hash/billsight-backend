package com.ldj.service.impl;

import com.ldj.config.EncryptProperties;
import com.ldj.utlis.AesGcmEncryptor;
import com.ldj.mapper.EngineMapper;
import com.ldj.pojo.BayesResult;
import com.ldj.pojo.EvalReport;
import com.ldj.pojo.EvalSample;
import com.ldj.service.BayesService;
import com.ldj.service.EvalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 贝叶斯引擎离线评测：
 * 把人工修正过的账单当留出集，重跑贝叶斯 predict，计算 accuracy / Macro-F1 / 标准差。
 * 纯只读：不写数据库、不触发反哺、不修改任何业务数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EvalServiceImpl implements EvalService {

    private final EngineMapper engineMapper;
    private final BayesService bayesService;
    private final EncryptProperties encryptProperties;

    @Override
    public EvalReport evaluate(Integer userId, Integer fold) {
        List<EvalSample> samples = engineMapper.selectEvalSamples(userId);
        if (samples == null || samples.isEmpty()) {
            return emptyReport();
        }

        // 逐条重跑贝叶斯预测，得到 [真实分类名, 预测分类名] 配对
        List<String[]> pairs = new ArrayList<>();
        for (EvalSample s : samples) {
            String merchant = decryptMerchant(s.getCounterpartyEnc());
            String text = (merchant == null ? "" : merchant)
                        + "," + (s.getSummary() == null ? "" : s.getSummary());
            Optional<BayesResult> r = bayesService.predict(text);
            String pred = r.isPresent() ? r.get().getBestCategory() : null;
            pairs.add(new String[]{s.getCategoryName(), pred});
        }

        Metrics full = computeMetrics(pairs);
        int k = (fold == null || fold < 2) ? 5 : Math.min(fold, pairs.size());
        List<Double> foldF1 = crossValidation(pairs, k);

        EvalReport report = new EvalReport();
        report.setSampleCount(pairs.size());
        report.setCategoryCount(full.categoryCount);
        report.setAccuracy(full.accuracy);
        report.setMacroF1(full.macroF1);
        report.setMacroPrecision(full.macroPrecision);
        report.setMacroRecall(full.macroRecall);
        report.setFold(k);
        report.setMacroF1Std(std(foldF1));
        report.setFoldMacroF1List(foldF1);
        report.setPerCategory(full.perCategory);

        log.info("贝叶斯评测完成：样本={}，分类数={}，accuracy={}，Macro-F1={}±{}",
                pairs.size(), full.categoryCount, full.accuracy, full.macroF1, std(foldF1));
        return report;
    }

    // ===== 指标计算 =====

    private static class Metrics {
        int categoryCount;
        double accuracy;
        double macroF1;
        double macroPrecision;
        double macroRecall;
        List<EvalReport.CategoryMetric> perCategory = new ArrayList<>();
    }

    private Metrics computeMetrics(List<String[]> pairs) {
        LinkedHashMap<String, Integer> labelIndex = new LinkedHashMap<>();
        for (String[] p : pairs) {
            if (p[0] != null) labelIndex.putIfAbsent(p[0], labelIndex.size());
        }
        int C = labelIndex.size();

        int[][] confusion = new int[C][C];
        int correct = 0;
        for (String[] p : pairs) {
            String truth = p[0], pred = p[1];
            if (truth != null) {
                int ti = labelIndex.get(truth);
                Integer pi = pred == null ? null : labelIndex.get(pred);
                if (pi != null) confusion[ti][pi]++;
            }
            if (Objects.equals(truth, pred)) correct++;
        }

        Metrics m = new Metrics();
        m.categoryCount = C;
        m.accuracy = pairs.isEmpty() ? 0.0 : (double) correct / pairs.size();

        double sumF1 = 0, sumP = 0, sumR = 0;
        List<String> names = new ArrayList<>(labelIndex.keySet());
        for (int i = 0; i < C; i++) {
            int tp = confusion[i][i];
            int fp = 0, fn = 0;
            for (int r = 0; r < C; r++) if (r != i) fp += confusion[r][i];
            for (int c = 0; c < C; c++) if (c != i) fn += confusion[i][c];

            double precision = (tp + fp == 0) ? 0.0 : (double) tp / (tp + fp);
            double recall    = (tp + fn == 0) ? 0.0 : (double) tp / (tp + fn);
            double f1 = (precision + recall == 0) ? 0.0
                    : 2 * precision * recall / (precision + recall);

            sumF1 += f1; sumP += precision; sumR += recall;

            EvalReport.CategoryMetric cm = new EvalReport.CategoryMetric();
            cm.setCategory(names.get(i));
            cm.setSampleCount(tp + fn);
            cm.setCorrect(tp);
            cm.setPrecision(round(precision));
            cm.setRecall(round(recall));
            cm.setF1(round(f1));
            m.perCategory.add(cm);
        }
        m.macroF1 = C == 0 ? 0.0 : sumF1 / C;
        m.macroPrecision = C == 0 ? 0.0 : sumP / C;
        m.macroRecall = C == 0 ? 0.0 : sumR / C;
        return m;
    }

    private List<Double> crossValidation(List<String[]> pairs, int k) {
        List<Double> folds = new ArrayList<>();
        int n = pairs.size();
        if (n < k) k = n;
        for (int f = 0; f < k; f++) {
            List<String[]> val = new ArrayList<>();
            for (int i = 0; i < n; i++) if (i % k == f) val.add(pairs.get(i));
            if (val.isEmpty()) continue;
            folds.add(computeMetrics(val).macroF1);
        }
        return folds;
    }

    private double std(List<Double> xs) {
        if (xs == null || xs.size() < 2) return 0.0;
        double mean = xs.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double var = xs.stream().mapToDouble(x -> (x - mean) * (x - mean)).sum() / (xs.size() - 1);
        return Math.sqrt(var);
    }

    private double round(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private EvalReport emptyReport() {
        EvalReport r = new EvalReport();
        r.setSampleCount(0);
        r.setCategoryCount(0);
        r.setAccuracy(0.0);
        r.setMacroF1(0.0);
        r.setMacroPrecision(0.0);
        r.setMacroRecall(0.0);
        r.setFold(0);
        r.setMacroF1Std(0.0);
        r.setPerCategory(List.of());
        return r;
    }

    /**
     * 解密评测样本中的商户名（加密后 selectEvalSamples 返回的是密文）。
     * 解密失败（如存量明文）时保留原值，保证评测不因单条异常而中断。
     */
    private String decryptMerchant(String encrypted) {
        if (encrypted == null || encrypted.isEmpty() || !encryptProperties.isEnabled()) {
            return encrypted;
        }
        try {
            return AesGcmEncryptor.decrypt(encrypted, encryptProperties.getKey());
        } catch (Exception e) {
            log.warn("评测样本商户名解密失败，保留原值：{}", e.getMessage());
            return encrypted;
        }
    }
}
