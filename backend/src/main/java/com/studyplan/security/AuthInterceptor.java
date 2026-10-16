package com.studyplan.security;

import java.util.Arrays;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.studyplan.common.BizException;
import com.studyplan.entity.User;
import com.studyplan.mapper.UserMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 所有 /api/** 接口（登录注册等白名单除外）的统一鉴权：
 * 1. 校验 JWT 签名与有效期 → 失败 401（安全测试 S8）
 * 2. 回库校验账号仍存在、未注销、token_version 一致 → 否则 401（重置密码后旧 token 失效）
 * 3. 账号被禁用 → 403
 * 4. 按路径前缀与 @RequireRole 校验角色 → 不符 403（S1、E6）
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtService jwtService;
    private final UserMapper userMapper;

    public AuthInterceptor(JwtService jwtService, UserMapper userMapper) {
        this.jwtService = jwtService;
        this.userMapper = userMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            throw BizException.unauthorized("请先登录");
        }
        JwtService.TokenClaims claims = jwtService.parse(header.substring(7).trim());
        if (claims == null) {
            throw BizException.unauthorized("登录已过期，请重新登录");
        }
        User user = userMapper.selectById(claims.userId());
        if (user == null || user.getDeletedAt() != null
                || !Objects.equals(user.getTokenVersion(), claims.version())) {
            throw BizException.unauthorized("登录已失效，请重新登录");
        }
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用，请联系管理员");
        }
        // 以数据库中的角色为准，不信任 token 里的角色字段
        Role role = Role.valueOf(user.getRole());

        String path = request.getRequestURI().substring(request.getContextPath().length());
        Role required = Role.requiredForPath(path);
        if (required != null && required != role) {
            throw BizException.forbidden();
        }
        RequireRole ann = method.getMethodAnnotation(RequireRole.class);
        if (ann == null) {
            ann = method.getBeanType().getAnnotation(RequireRole.class);
        }
        if (ann != null && Arrays.stream(ann.value()).noneMatch(r -> r == role)) {
            throw BizException.forbidden();
        }
        UserContext.set(new UserContext.CurrentUser(user.getId(), role));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        UserContext.clear();
    }
}
