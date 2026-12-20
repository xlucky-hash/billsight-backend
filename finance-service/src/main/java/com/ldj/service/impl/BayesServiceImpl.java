package com.ldj.service.impl;

import com.ldj.mapper.BayesCategoryStatMapper;
import com.ldj.mapper.BayesWordFreqMapper;
import com.ldj.pojo.BayesCategoryStat;
import com.ldj.pojo.BayesResult;
import com.ldj.pojo.BayesWordFreq;
import com.ldj.service.BayesService;
import jakarta.annotation.PostConstruct;
import lombok.AllArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@RequiredArgsConstructor
public class BayesServiceImpl implements BayesService {
    private final BayesCategoryStatMapper bayesCategoryStatMapper;
    private final BayesWordFreqMapper bayesWordFreq;

    // 存储分类中出现的总账单
    private Map<String, Integer> categoryDocCount = new ConcurrentHashMap<>();
    // 存储分类中出现的总词数
    private Map<String, Integer> categoryTotalWords = new ConcurrentHashMap<>();
    // 存储该分类中出现的词
    private Map<String, Map<String, Integer>> wordFreq = new ConcurrentHashMap<>();
    // 计算数据库中存储的所有账单总数
    int totalDoc = 0;
    // 回滚栈 记录最新一次回滚记录
    private final Deque<TrainDelta> trainHistory = new ArrayDeque<>();

    @AllArgsConstructor
    private static class TrainDelta {
        final String category;               // 学习的分类名
        final int addCount;                  // 本次新增的总词数
        final Set<String> uniqueWords;       // 本次涉及的去重词
        final Map<String, Integer> prevFreq; // 每个词在本次学习「之前」的频次
        final boolean categoryExisted;       // 该分类在学习前是否已存在
    }

    @PostConstruct
    @Override
    public void load() {
        // 1.从数据库中加载所有表
        List<BayesCategoryStat> bayesCategoryStats = bayesCategoryStatMapper.selectAll();
        List<BayesWordFreq> bayesWordFreqs = bayesWordFreq.selectAll();
        // 2.遍历集合并存储
        for (BayesCategoryStat data : bayesCategoryStats) {
            categoryDocCount.put(data.getCategoryName(), data.getDocCount());
            categoryTotalWords.put(data.getCategoryName(), data.getTotalWords());
            totalDoc += data.getDocCount();
        }

        for (BayesWordFreq freq : bayesWordFreqs) {
            wordFreq.computeIfAbsent(freq.getCategoryName(), k -> new ConcurrentHashMap<>()).put(freq.getWord(), freq.getFreqCount());
        }

        log.info("数据库中的数据已加载到内存中，分类：{}", wordFreq);

    }

    @Transactional(rollbackFor =  Exception.class)
    @Override
    public synchronized void train(String category, String text) {
        // 1.判断文本
        if(text == null || text.isBlank() || totalDoc == 0) return;
        // 2.判断集合中是否有这个分类，如果没有则创建
        Map<String, Integer> categoryText = wordFreq.computeIfAbsent(category, k -> new ConcurrentHashMap<>());
        String[] word = text.trim().split("[\\s,，、]+");
        int addCount = 0;
        Set<String> uniqueWords = new HashSet<>();
        // 3.遍历出现的文本，将文本中的数据添加
        for (String s : word) {
            if(s.isBlank()) continue;
            categoryText.merge(s, 1, Integer::sum);
            addCount++;
            uniqueWords.add(s);
        }
        // 4.更新数据库
        if(uniqueWords.isEmpty())return;

        // 5.将此次训练的原始数据添加到回滚栈中，方便后续回滚最新的一次操作
        Map<String, Integer> prevFreq = new HashMap<>();
        for (String w : uniqueWords) {
            // 将训练前的数据存储到集合中 训练前 = 当前 - 1
            prevFreq.put(w, categoryText.getOrDefault(w, 0) - 1);
        }
        boolean categoryExisted = categoryDocCount.containsKey(category);

        trainHistory.push(new TrainDelta(category, addCount, uniqueWords, prevFreq, categoryExisted));


        bayesWordFreq.insertOrIncrement(category, uniqueWords);

        // 5.更新内存中的数据
        categoryDocCount.merge(category, 1, Integer::sum);
        categoryTotalWords.merge(category, addCount, Integer::sum);
        totalDoc ++;

        bayesCategoryStatMapper.insertOrUpdate(category, addCount);

        log.info("数据已经反哺，反哺的分类为：{}，更新的词语为：{}，当前可回滚步数：{}", category, text, trainHistory.size());
    }

    @Override
    public Optional<BayesResult> predict(String text) {
        if(text == null || text.isBlank() || totalDoc == 0)
            return Optional.empty();
        String[] words = text.trim().split("[\\s,，、]+");
        if(words.length == 0)
            return Optional.empty();

        // 获取总词汇
        Set<String> categoryWords = new HashSet<>();
        for(Map<String, Integer> map : wordFreq.values())
        {
            categoryWords.addAll(map.keySet());
        }
        int T = categoryWords.size();

        // 收集每个分类的得分（不再只留最高分，保留全部分布供 Top3 使用）
        Map<String, Double> scoreMap = new HashMap<>();
        for (String category : categoryDocCount.keySet()) {
            // 计算该分类的先验概率
            double categoryProd = (double) categoryDocCount.get(category) / totalDoc;
            // 定义一个变量，让每个词组之间连×
            double likelihood = 1.0;
            // 拿到该分类总出现的所有词
            Map<String, Integer> categoryWord = wordFreq.getOrDefault(category, Collections.emptyMap());
            // 拿到该分类下出现过的词的总数
            Integer categoryWordNumber = categoryTotalWords.getOrDefault(category, 0);
            for (String word : words) {
                if(word.isBlank()) continue;
                // 判断这个词是否存在过
                Integer categoryWordTimes = categoryWord.getOrDefault(word, 0);
                double wordProd = (double) (categoryWordTimes + 1) / (categoryWordNumber + T);
                likelihood *= wordProd;
            }
            double finalScore = likelihood * categoryProd;

            log.debug("分类 [{}] 的得分: {}", category, finalScore);
            scoreMap.put(category, finalScore);
        }

        if(scoreMap.isEmpty())
            return Optional.empty();

        // 按分数降序取前 3
        List<Map.Entry<String, Double>> top3 = scoreMap.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(3)
                .toList();

        // 归一化：前三名分数 ÷ 三者总和，使概率之和 = 1
        double sum = top3.stream().mapToDouble(Map.Entry::getValue).sum();
        List<BayesResult.Candidate> candidates = top3.stream()
                .map(e -> new BayesResult.Candidate(
                        e.getKey(),
                        sum > 0 ? e.getValue() / sum : 0.0))
                .toList();

        BayesResult result = new BayesResult();
        result.setBestCategory(top3.getFirst().getKey());
        result.setBestScore(top3.getFirst().getValue());
        result.setCandidates(candidates);
        return Optional.of(result);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public synchronized boolean rollback() {
        TrainDelta poll = trainHistory.poll();
        if (poll == null) {
            log.warn("没有可回滚的反哺学习记录");
            return false;
        }

        try {
            // 1. 反向扣减内存词频
            Map<String, Integer> categoryText = wordFreq.get(poll.category);
            if (categoryText != null) {
                for (String w : poll.uniqueWords) {
                    Integer old = poll.prevFreq.getOrDefault(w, 0);
                    // 学习前不存在（旧频次<=0）→ 直接移除该词；否则还原旧频次
                    if (old <= 0) {
                        categoryText.remove(w);
                    } else {
                        categoryText.put(w, old);
                    }
                }
                // 该分类词表已空 → 移除整个分类词表
                if (categoryText.isEmpty()) {
                    wordFreq.remove(poll.category);
                }
            }

            // 2. 反向扣减分类统计（内存）
            categoryDocCount.computeIfPresent(poll.category, (k, v) -> v - 1 <= 0 ? null : v - 1);
            categoryTotalWords.computeIfPresent(poll.category, (k, v) -> Math.max(0, v - poll.addCount));
            totalDoc = Math.max(0, totalDoc - 1);

            // 3. 反向扣减数据库
            bayesWordFreq.decrementWordFreq(poll.category, poll.uniqueWords);
            bayesCategoryStatMapper.decrementDocCount(poll.category, poll.addCount);

            log.info("已回滚一次反哺学习：分类={}，回滚词数={}，剩余可回滚步数={}",
                    poll.category, poll.uniqueWords.size(), trainHistory.size());
            return true;

        } catch (Exception e) {
            // 数据库扣减失败时，把内存侧恢复回去，避免内存与库不一致
            log.error("回滚失败，尝试恢复内存状态：{}", e.getMessage());
            restoreMemory(poll);
            throw new RuntimeException("回滚失败", e);
        }
    }

    /**
     * 回滚失败时的内存补偿：把 delta 重新加回内存，保证内存与数据库一致。
     */
    private void restoreMemory(TrainDelta delta) {
        Map<String, Integer> categoryText = wordFreq.computeIfAbsent(delta.category, k -> new ConcurrentHashMap<>());
        for (String w : delta.uniqueWords) {
            categoryText.merge(w, 1, Integer::sum);
        }
        categoryDocCount.merge(delta.category, 1, Integer::sum);
        categoryTotalWords.merge(delta.category, delta.addCount, Integer::sum);
        totalDoc++;
        // 把这次 delta 放回栈顶，等待下次重试
        trainHistory.push(delta);
    }

    @Override
    public int pendingRollbackCount() {
        return trainHistory.size();
    }
}
