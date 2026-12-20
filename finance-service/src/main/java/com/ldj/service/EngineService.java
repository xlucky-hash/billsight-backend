package com.ldj.service;

import com.ldj.pojo.EngineOverview;

/**
 * 智能引擎看板服务
 */
public interface EngineService {

    /** 获取当前用户的引擎看板汇总数据 */
    EngineOverview overview(Integer userId);
}
