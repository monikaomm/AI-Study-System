package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.studyplan.support.ApiTestBase;

/**
 * 应用时钟（北京时间）必须与数据库 NOW() 一致：seed.sql 与部分 SQL 用 NOW() 写时间，业务代码用 Clock 比较。
 * 本机曾出现 Windows 为伦敦时区、MySQL 为北京时区，两者差 7 小时，导致锁定 / 验证码过期判断全错。
 */
class ClockConsistencyTest extends ApiTestBase {

    @Autowired
    private Clock clock;

    @Test
    void databaseNowMatchesApplicationClock() {
        LocalDateTime db = jdbc.queryForObject("SELECT NOW()", LocalDateTime.class);
        LocalDateTime app = LocalDateTime.now(clock);
        assertThat(Duration.between(db, app).abs()).isLessThan(Duration.ofSeconds(5));
        assertThat(jdbc.queryForObject("SELECT @@session.time_zone", String.class)).isEqualTo("+08:00");
    }
}
