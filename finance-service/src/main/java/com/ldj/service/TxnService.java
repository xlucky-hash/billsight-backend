package com.ldj.service;

import com.ldj.pojo.CategoryPageResult;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.Txn;

public interface TxnService {
    Txn updateCategoryById(Integer id, Integer CategoryId);

    InfoOption<Txn> selectByPage(CategoryPageResult categoryPageResult);

    Txn selectById(Integer id);
}
