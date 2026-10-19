package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.studyplan.config.AppProperties;
import com.studyplan.entity.User;
import com.studyplan.service.BootstrapAccount;
import com.studyplan.support.ApiTestBase;
import com.studyplan.support.TestDatabase;

/** 不导入演示数据的部署：空库时按 BOOTSTRAP_* 创建首个账号；已有用户时什么也不做；配置不合法时启动失败 */
class BootstrapApiTest extends ApiTestBase {

    @Autowired
    private BootstrapAccount bootstrap;
    @Autowired
    private AppProperties props;
    @Autowired
    private DataSource dataSource;

    private void configure(String phone, String password, String role) {
        AppProperties.Bootstrap b = props.getBootstrap();
        b.setPhone(phone);
        b.setPassword(password);
        b.setRole(role);
        b.setNickname("王老师");
    }

    @AfterEach
    void clear() {
        configure(null, null, "TEACHER");
    }

    @Test
    void emptyDatabaseGetsTheFirstAccountWhichCanLogIn() throws Exception {
        TestDatabase.empty(dataSource);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user", Integer.class)).isZero();
        configure("13512345678", "Start2026x", "TEACHER");
        User u = bootstrap.create();
        assertThat(u).isNotNull();
        postJson("/api/auth/login", null, Map.of("phone", "13512345678", "password", "Start2026x"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.role").value("TEACHER"))
                .andExpect(jsonPath("$.data.homePath").value("/teacher"));
        // 再启动一次（变量还留着）：已有用户，不再创建
        assertThat(bootstrap.create()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user", Integer.class)).isEqualTo(1);
    }

    @Test
    void firstStudentAccountGetsAnEmptyProfile() {
        TestDatabase.empty(dataSource);
        configure("13512345679", "Start2026x", "STUDENT");
        User u = bootstrap.create();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM student_profile WHERE user_id = ?", Integer.class, u.getId())).isEqualTo(1);
    }

    @Test
    void existingUsersMeanNothingIsCreated() {
        configure("13512345678", "Start2026x", "TEACHER");
        int before = jdbc.queryForObject("SELECT COUNT(*) FROM user", Integer.class);
        assertThat(bootstrap.create()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user", Integer.class)).isEqualTo(before);
        configure(null, null, "TEACHER");
        assertThat(bootstrap.create()).isNull(); // 没配置：什么也不做
    }

    @Test
    void invalidSettingsFailFast() {
        TestDatabase.empty(dataSource);
        configure("13512345678", "short1", "TEACHER");
        assertThatThrownBy(() -> bootstrap.create()).isInstanceOf(IllegalStateException.class).hasMessageContaining("8~20");
        configure("135123", "Start2026x", "TEACHER");
        assertThatThrownBy(() -> bootstrap.create()).isInstanceOf(IllegalStateException.class).hasMessageContaining("手机号");
        configure("13512345678", "Start2026x", "GUEST");
        assertThatThrownBy(() -> bootstrap.create()).isInstanceOf(IllegalStateException.class).hasMessageContaining("BOOTSTRAP_ROLE");
        configure("13512345678", null, "TEACHER");
        assertThatThrownBy(() -> bootstrap.create()).isInstanceOf(IllegalStateException.class).hasMessageContaining("BOOTSTRAP_PASSWORD");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user", Integer.class)).isZero();
    }

    /** 无演示数据的部署可以直接引导出第一个管理员，否则后台管理进不去 */
    @Test
    void adminCanBeBootstrapped() throws Exception {
        TestDatabase.empty(dataSource);
        configure("13512345678", "Start2026x", "ADMIN");
        User u = bootstrap.create();
        assertThat(u.getRole()).isEqualTo("ADMIN");
        assertThat(login("13512345678", "Start2026x")).isNotBlank();
    }
}
