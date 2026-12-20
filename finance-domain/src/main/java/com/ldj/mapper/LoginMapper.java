package com.ldj.mapper;

import com.ldj.pojo.LoginInfo;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface LoginMapper {
    @Select("select id, username, name from app_user where username = #{username} and password = #{password} and status = 1")
    LoginInfo selectUserInfoByNameAndPwd(LoginInfo loginInfo);
}
