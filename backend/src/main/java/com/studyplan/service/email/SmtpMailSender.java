package com.studyplan.service.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import com.studyplan.config.AppProperties;

import jakarta.annotation.PostConstruct;

/**
 * 真实 SMTP 发信（QQ 邮箱 / 163 / 企业邮箱都行）。
 *
 * 用 app.mail.* 自己建 JavaMailSenderImpl，不吃 spring.mail.* 的自动配置，
 * 这样全部配置集中在一处，模板与端口也由我们自己决定。
 */
@Component
@ConditionalOnProperty(prefix = "app.mail", name = "provider", havingValue = "smtp")
public class SmtpMailSender implements MailSender {

    private static final Logger log = LoggerFactory.getLogger(SmtpMailSender.class);

    private final AppProperties.Mail cfg;
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();

    public SmtpMailSender(AppProperties props) {
        this.cfg = props.getMail();
    }

    @PostConstruct
    void init() {
        sender.setHost(cfg.getHost());
        sender.setPort(cfg.getPort());
        sender.setUsername(cfg.getUsername());
        sender.setPassword(cfg.getPassword());
        sender.setDefaultEncoding("UTF-8");
        sender.getJavaMailProperties().put("mail.smtp.auth", "true");
        // 465 走 SSL，587 走 STARTTLS
        if (cfg.getPort() == 465) {
            sender.getJavaMailProperties().put("mail.smtp.ssl.enable", "true");
        } else {
            sender.getJavaMailProperties().put("mail.smtp.starttls.enable", "true");
        }
        sender.getJavaMailProperties().put("mail.smtp.timeout", "8000");
    }

    @Override
    public void send(String email, String code, String scene) {
        SimpleMailMessage msg = new SimpleMailMessage();
        msg.setFrom(cfg.getFrom());
        msg.setTo(email);
        msg.setSubject("【错题本】" + sceneText(scene) + "验证码");
        msg.setText("你的验证码是 " + code + "，5 分钟内有效。\n\n如非本人操作，请忽略这封邮件。");
        sender.send(msg);
        log.info("[邮件已发送] 场景={} 邮箱={}", scene, email);
    }

    private static String sceneText(String scene) {
        return switch (scene) {
            case "REGISTER" -> "注册";
            case "LOGIN" -> "登录";
            case "RESET" -> "找回密码";
            default -> "";
        };
    }
}
