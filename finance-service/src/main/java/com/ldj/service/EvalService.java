package com.ldj.service;

import com.ldj.pojo.EvalReport;

public interface EvalService {

    /**
     * 对当前用户的贝叶斯引擎做离线评测（留出集 = 人工修正过的账单）。
     * @param userId 用户ID
     * @param fold   交叉验证折数（默认 5）
     */
    EvalReport evaluate(Integer userId, Integer fold);
}
