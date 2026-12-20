package com.ldj.service.impl;

import com.ldj.mapper.AccountsMapper;
import com.ldj.pojo.Account;
import com.ldj.service.AccountsService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class AccountsServiceImpl implements AccountsService {

    @Autowired
    private AccountsMapper accountsMapper;

    @Override
    public List<Account> selectAccounts() {
        return accountsMapper.selectAllAccounts();
    }

    @Override
    public void save(Account account) {
        account.setCreatedTime(LocalDateTime.now());
        account.setUpdatedTime(LocalDateTime.now());
        accountsMapper.saveAccountInfo(account);
    }

    @Override
    public void updateAccountInfo(Account account) {
        account.setUpdatedTime(LocalDateTime.now());
        accountsMapper.updateAccount(account);
    }

    @Override
    public void deleteAccount(Integer id) {
        accountsMapper.deleteAccountById(id);
    }
}
