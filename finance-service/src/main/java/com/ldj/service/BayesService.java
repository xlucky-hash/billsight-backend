package com.ldj.service;

import com.ldj.pojo.BayesResult;

import java.util.Deque;
import java.util.Optional;

public interface BayesService {
    public void load();

    public void train(String category, String text);

    public Optional<BayesResult> predict(String text);

    /*
    * 回滚操作，退回上一次学习结果
    * 返回true 回滚成功
    * 返回false 回滚失败
    * */
    public boolean rollback();

    public int pendingRollbackCount();
}
