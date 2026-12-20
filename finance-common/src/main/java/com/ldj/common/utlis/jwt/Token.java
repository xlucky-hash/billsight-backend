package com.ldj.common.utlis.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.stereotype.Component;

import java.util.Date;
import java.util.Map;

@Component
public class Token {
    // 设置签名算法
    private static final SignatureAlgorithm SIGNATURE_ALGORITHM = SignatureAlgorithm.HS256;
    // 设置密钥
    private static final String SECRET_KET = "Y21xbG92ZWxkag==";
    // 设置有效时间
    private static final long TIMEOUT = 3600 * 1000;

    public static String createToken(Map<String, Object> claims) {
        return Jwts.builder()
                .signWith(SIGNATURE_ALGORITHM, SECRET_KET)
                .setClaims(claims)
                .setExpiration(new Date(System.currentTimeMillis() + TIMEOUT))
                .compact();
    }

    public static Claims parseToken(String token) {
        return Jwts.parser()
                .setSigningKey(SECRET_KET)
                .parseClaimsJws(token)
                .getBody();
    }
}
