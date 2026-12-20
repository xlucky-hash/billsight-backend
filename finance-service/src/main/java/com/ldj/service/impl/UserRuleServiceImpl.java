package com.ldj.service.impl;
import com.ldj.mapper.UserRuleMapper;
import com.ldj.pojo.UserRule;
import com.ldj.service.UserRuleService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class UserRuleServiceImpl implements UserRuleService {
    private final UserRuleMapper userRuleMapper;

    @Override
    public List<UserRule> selectUserRules(Integer userId) {
        return userRuleMapper.selectUserRule(userId);
    }

    @Override
    public void deleteById(Integer id) {
        userRuleMapper.deleteById(id);
    }
}
