package com.studyplan.service.email;

/**
 * 邮件下发接口。与 SmsSender 一样只留一个方法：
 * 演示 / 开发用 MockMailSender（只打日志），配置 MAIL_PROVIDER=smtp 后换成真实 SMTP。
 */
public interface MailSender {
    void send(String email, String code, String scene);
}
