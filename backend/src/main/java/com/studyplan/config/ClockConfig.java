package com.studyplan.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 全系统唯一的时间来源：北京时间。
 * 业务代码一律用 LocalDateTime.now(clock)，不用无参 now()（取的是服务器操作系统时区，部署环境一变就错位）；
 * 数据库连接同时把会话时区固定为 +08:00（见 application.yml 的 DB_URL），使 SQL 里的 NOW() 与之一致。
 */
@Configuration
public class ClockConfig {

    public static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Bean
    public Clock clock() {
        return Clock.system(ZONE);
    }
}
