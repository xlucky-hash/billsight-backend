package com.ldj.service;

import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.PageResult;

public interface CorrectionEventService {
    InfoOption<CorrectionEvent> selectForPage(PageResult pageResult);
}
