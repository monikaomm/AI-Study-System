package com.studyplan.service.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 开发期的短信 Mock：验证码只打印到后端控制台（UC-C-01 E7 允许）。 */
@Component
public class MockSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(MockSmsSender.class);

    @Override
    public void send(String phone, String code, String scene) {
        log.info("[Mock 短信] 场景={} 手机号={} 验证码={}", scene, phone, code);
    }
}
