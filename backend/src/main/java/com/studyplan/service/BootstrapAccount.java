package com.studyplan.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.studyplan.config.AppProperties;
import com.studyplan.entity.User;
import com.studyplan.security.Role;

/**
 * 首个账号：部署时不导入演示数据（LOAD_DEMO_DATA=false），库里没有任何用户，又没有管理后台，谁都登录不了。
 * 设了 BOOTSTRAP_PHONE 与 BOOTSTRAP_PASSWORD 时，启动时在空库里创建这个账号（默认老师）；
 * 库里已有任何用户就什么也不做，所以变量留在 .env 里也不会成为后门，但建议用完删掉。
 * 配置不合法（手机号 / 密码格式、角色）直接启动失败，避免以为建好了其实没有。
 */
@Component
public class BootstrapAccount implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAccount.class);

    private final AppProperties props;
    private final AuthService auth;

    public BootstrapAccount(AppProperties props, AuthService auth) {
        this.props = props;
        this.auth = auth;
    }

    @Override
    public void run(ApplicationArguments args) {
        create();
    }

    /** 返回新建的账号；没配置或库里已有用户时返回 null */
    public User create() {
        AppProperties.Bootstrap b = props.getBootstrap();
        if (b.getPhone() == null || b.getPhone().isBlank()) {
            return null;
        }
        if (b.getPassword() == null || b.getPassword().isBlank()) {
            throw new IllegalStateException("设置了 BOOTSTRAP_PHONE 就必须同时设置 BOOTSTRAP_PASSWORD");
        }
        Role role;
        try {
            role = Role.valueOf(b.getRole() == null || b.getRole().isBlank() ? "TEACHER" : b.getRole().trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("BOOTSTRAP_ROLE 只能是 TEACHER / STUDENT / PARENT");
        }
        if (role != Role.TEACHER && role != Role.STUDENT && role != Role.PARENT) {
            throw new IllegalStateException("BOOTSTRAP_ROLE 只能是 TEACHER / STUDENT / PARENT");
        }
        User u;
        try {
            u = auth.createInitialAccount(b.getPhone().trim(), b.getPassword(), role, b.getNickname());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
        if (u == null) {
            log.info("库里已有用户，跳过首个账号的创建（可以从 .env 删掉 BOOTSTRAP_* 了）");
        } else {
            log.info("已创建首个账号：{} {}（id={}）。登录后可从 .env 删掉 BOOTSTRAP_*", role, mask(u.getPhone()), u.getId());
        }
        return u;
    }

    private static String mask(String phone) {
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }
}
