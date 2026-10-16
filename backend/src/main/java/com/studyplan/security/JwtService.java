package com.studyplan.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Component;

import com.studyplan.config.AppProperties;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * 签发与校验 JWT。载荷含 userId、role 与 ver（= user.token_version）：
 * 重置密码时 token_version + 1，旧 token 的 ver 对不上即失效（UC-C-03）。
 */
@Component
public class JwtService {

    public record TokenClaims(Long userId, Role role, Integer version) {
    }

    private final SecretKey key;
    private final Duration ttl;

    public JwtService(AppProperties props) {
        String secret = props.getJwt().getSecret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("环境变量 JWT_SECRET 未设置或少于 32 字节，后端拒绝启动");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttl = props.getJwt().getTtl();
    }

    public String issue(Long userId, Role role, int version) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("role", role.name())
                .claim("ver", version)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }

    public long ttlSeconds() {
        return ttl.toSeconds();
    }

    /** 签名错误、已过期、格式不对一律返回 null，由调用方回 401 */
    public TokenClaims parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return new TokenClaims(Long.valueOf(c.getSubject()), Role.valueOf(c.get("role", String.class)),
                    c.get("ver", Integer.class));
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }
}
