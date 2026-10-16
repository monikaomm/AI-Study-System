package com.studyplan.security;

import com.studyplan.common.BizException;

/** 当前请求的登录用户，由 AuthInterceptor 写入、请求结束时清除。 */
public final class UserContext {

    public record CurrentUser(Long id, Role role) {
    }

    private static final ThreadLocal<CurrentUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    static void set(CurrentUser user) {
        HOLDER.set(user);
    }

    static void clear() {
        HOLDER.remove();
    }

    public static CurrentUser get() {
        CurrentUser user = HOLDER.get();
        if (user == null) {
            throw BizException.unauthorized("请先登录");
        }
        return user;
    }

    public static Long userId() {
        return get().id();
    }
}
