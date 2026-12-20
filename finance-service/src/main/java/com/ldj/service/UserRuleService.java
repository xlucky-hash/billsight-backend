package com.ldj.service;

import com.ldj.pojo.UserRule;

import java.util.List;

public interface UserRuleService {
    List<UserRule> selectUserRules(Integer userId);

    void deleteById(Integer id);
}
