package com.studyplan.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.entity.EmailCode;
import com.studyplan.mapper.EmailCodeMapper;
import com.studyplan.service.email.MailSender;

/** 邮箱验证码：规则与短信完全一致，只是通道换成邮件。 */
@Service
public class EmailCodeService {

    private final EmailCodeMapper mapper;
    private final MailSender mailSender;
    private final AppProperties.Mail cfg;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public EmailCodeService(EmailCodeMapper mapper, MailSender mailSender, AppProperties props, Clock clock) {
        this.mapper = mapper;
        this.mailSender = mailSender;
        this.cfg = props.getMail();
        this.clock = clock;
    }

    /** @return 开发环境返回验证码明文（代替真实邮件），生产返回 null */
    public String send(String email, String scene) {
        LocalDateTime now = LocalDateTime.now(clock);
        EmailCode latest = latest(email, scene);
        if (latest != null) {
            LocalDateTime resendAt = latest.getCreateTime().plus(cfg.getResendInterval());
            if (now.isBefore(resendAt)) {
                long wait = Math.max(1, Duration.between(now, resendAt).toSeconds());
                throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "EMAIL_CODE_TOO_FREQUENT",
                        "请 " + wait + " 秒后再获取验证码", wait);
            }
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        EmailCode row = new EmailCode();
        row.setEmail(email);
        row.setCode(code);
        row.setScene(scene);
        row.setFailCount(0);
        row.setUsed(0);
        row.setExpireAt(now.plus(cfg.getTtl()));
        row.setCreateTime(now);
        mapper.insert(row);
        mailSender.send(email, code, scene);
        return cfg.isExposeCode() ? code : null;
    }

    /** 校验并消费。独立事务提交，外层业务回滚也不退试错次数。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = BizException.class)
    public void verifyAndConsume(String email, String scene, String code) {
        EmailCode latest = latest(email, scene);
        if (latest == null || latest.getUsed() == 1) {
            throw codeError("EMAIL_CODE_INVALID", "验证码已失效，请重新获取");
        }
        if (latest.getExpireAt().isBefore(LocalDateTime.now(clock))) {
            throw codeError("EMAIL_CODE_EXPIRED", "验证码已过期，请重新获取");
        }
        boolean match = MessageDigest.isEqual(latest.getCode().getBytes(StandardCharsets.UTF_8),
                code.getBytes(StandardCharsets.UTF_8));
        if (!match) {
            int fails = latest.getFailCount() + 1;
            boolean exhausted = fails >= cfg.getMaxFails();
            mapper.update(null, new LambdaUpdateWrapper<EmailCode>()
                    .eq(EmailCode::getId, latest.getId())
                    .set(EmailCode::getFailCount, fails)
                    .set(exhausted, EmailCode::getUsed, 1));
            if (exhausted) {
                throw codeError("EMAIL_CODE_LOCKED", "验证码错误次数过多，请重新获取验证码");
            }
            throw codeError("EMAIL_CODE_WRONG", "验证码错误");
        }
        mapper.update(null, new LambdaUpdateWrapper<EmailCode>()
                .eq(EmailCode::getId, latest.getId())
                .set(EmailCode::getUsed, 1));
    }

    public long ttlSeconds() {
        return cfg.getTtl().toSeconds();
    }

    public long resendSeconds() {
        return cfg.getResendInterval().toSeconds();
    }

    private EmailCode latest(String email, String scene) {
        return mapper.selectOne(new LambdaQueryWrapper<EmailCode>()
                .eq(EmailCode::getEmail, email)
                .eq(EmailCode::getScene, scene)
                .orderByDesc(EmailCode::getId)
                .last("LIMIT 1"));
    }

    private static BizException codeError(String code, String message) {
        return new BizException(HttpStatus.BAD_REQUEST, code, message);
    }
}
