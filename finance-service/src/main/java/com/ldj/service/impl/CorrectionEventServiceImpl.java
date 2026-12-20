package com.ldj.service.impl;

import com.github.pagehelper.Page;
import com.github.pagehelper.PageHelper;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import com.ldj.mapper.CorrectionEventMapper;
import com.ldj.pojo.CorrectionEvent;
import com.ldj.pojo.InfoOption;
import com.ldj.pojo.PageResult;
import com.ldj.service.CorrectionEventService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CorrectionEventServiceImpl implements CorrectionEventService {
    private final CorrectionEventMapper correctionEventMapper;


    @Override
    public InfoOption<CorrectionEvent> selectForPage(PageResult pageResult) {
        Integer userId = CurrentHolder.getCurrentUserId();
        PageHelper.startPage(pageResult.getPage(), pageResult.getPageSize());
        List<CorrectionEvent> dataCorrection = correctionEventMapper.selectByPage(pageResult,userId);
        Page<CorrectionEvent> result = (Page<CorrectionEvent>) dataCorrection;
        return new InfoOption<>(result.getTotal(), result.getResult());
    }
}
