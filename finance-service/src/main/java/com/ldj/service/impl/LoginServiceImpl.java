package com.ldj.service.impl;

import com.ldj.common.utlis.jwt.Token;
import com.ldj.mapper.LoginMapper;
import com.ldj.pojo.LoginInfo;
import com.ldj.service.LoginService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LoginServiceImpl implements LoginService {
    private final LoginMapper loginMapper;

    @Override
    public LoginInfo login(LoginInfo loginInfo) {
        LoginInfo userInfo = loginMapper.selectUserInfoByNameAndPwd(loginInfo);
        if(userInfo != null)
        {
            Map<String, Object> map = new HashMap<>();
            map.put("id", userInfo.getId());
            map.put("name", userInfo.getName());
            String token = Token.createToken(map);
            userInfo.setToken(token);
        }
        return userInfo;
    }
}
