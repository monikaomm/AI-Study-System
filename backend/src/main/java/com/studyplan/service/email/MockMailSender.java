package com.studyplan.service.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 未配置 SMTP 时的邮件 Mock：验证码只打印到后端日志。 */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "provider", havingValue = "mock", matchIfMissing = true)
public class MockMailSender implements MailSender {

    private static final Logger log = LoggerFactory.getLogger(MockMailSender.class);

    @Override
    public void send(String email, String code, String scene) {
        log.info("[Mock 邮件] 场景={} 邮箱={} 验证码={}", scene, email, code);
    }
}
