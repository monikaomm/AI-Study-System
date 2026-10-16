package com.studyplan.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明接口允许的角色，可标在 Controller 类或方法上（方法上的优先）。
 * AuthInterceptor 在服务端校验，不能只靠前端路由守卫（UC-C-02 业务规则）。
 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireRole {
    Role[] value();
}
