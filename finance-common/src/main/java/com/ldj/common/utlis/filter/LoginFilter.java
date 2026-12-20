package com.ldj.common.utlis.filter;


import com.ldj.common.utlis.jwt.Token;
import com.ldj.common.utlis.threadlocal.CurrentHolder;
import jakarta.servlet.*;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.Map;

@Slf4j
@WebFilter(urlPatterns = "/*", asyncSupported = true)
public class LoginFilter implements Filter {
    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain filterChain) throws IOException, ServletException {
        // 将类型强转为Http类型
        HttpServletRequest request = (HttpServletRequest)  servletRequest;
        HttpServletResponse response = (HttpServletResponse)  servletResponse;
        String URL = request.getRequestURI();
        // 登录请求、分享访问（只读，无需登录）直接放行
        if(URL.contains("/login") || URL.contains("/share/r/")){
            log.info("登录或分享访问请求直接放行");
            filterChain.doFilter(servletRequest,servletResponse);
            return;
        }
        String token = request.getHeader("token");
        if(token == null || token.isEmpty())
        {
            log.info("token为空的");
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        try {
            Map<String, Object> claims = Token.parseToken(token);
            Integer id = (Integer) claims.get("id");
            CurrentHolder.setThreadLocal(id);
            filterChain.doFilter(servletRequest,servletResponse);
        } catch (Exception e) {
            log.info("token无效");
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        }finally{
            CurrentHolder.removeThreadLocal();
        }
    }
}
