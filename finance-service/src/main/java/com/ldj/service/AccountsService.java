package com.ldj.service;

import com.ldj.pojo.Account;

import java.util.List;

public interface AccountsService {
    List<Account> selectAccounts();

    void save(Account account);

    void updateAccountInfo(Account account);

    void deleteAccount(Integer id);
}
