package com.ldj.mapper;

import com.ldj.pojo.Account;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface AccountsMapper {

    @Select("select * from account where status = 1")
    List<Account> selectAllAccounts();

    @Select("select * from account where id = #{id}")
    Account selectById(Integer id);

    @Insert("insert into account(user_id, name, type, balance, created_time, updated_time)" +
            " values(#{userId}, #{name}, #{type}, #{balance}, #{createdTime}, #{updatedTime}) ")
    void saveAccountInfo(Account account);

    void updateAccount(Account account);

    @Update("update account set status = 0 where id = #{id}")
    void deleteAccountById(Integer id);
}
