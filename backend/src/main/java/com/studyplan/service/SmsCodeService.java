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
import com.studyplan.entity.SmsCode;
import com.studyplan.mapper.SmsCodeMapper;
import com.studyplan.service.sms.SmsSender;

/**
 * 验证码：6 位数字、5 分钟有效、60 秒内不重复下发、单个验证码最多试错 5 次（UC-C-01 业务规则）。
 * 同一手机号 + 场景只认最新的一条，旧验证码在新验证码发出后自动作废。
 */
@Service
public class SmsCodeService {

    private final SmsCodeMapper smsCodeMapper;
    private final SmsSender smsSender;
    private final AppProperties.Sms cfg;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public SmsCodeService(SmsCodeMapper smsCodeMapper, SmsSender smsSender, AppProperties props, Clock clock) {
        this.smsCodeMapper = smsCodeMapper;
        this.smsSender = smsSender;
        this.cfg = props.getSms();
        this.clock = clock;
    }

    /** @return 开发环境返回验证码明文（代替短信），生产环境返回 null */
    public String send(String phone, String scene) {
        LocalDateTime now = LocalDateTime.now(clock);
        SmsCode latest = latest(phone, scene);
        if (latest != null) {
            LocalDateTime resendAt = latest.getCreateTime().plus(cfg.getResendInterval());
            if (now.isBefore(resendAt)) {
                long wait = Math.max(1, Duration.between(now, resendAt).toSeconds());
                throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "SMS_TOO_FREQUENT",
                        "请 " + wait + " 秒后再获取验证码", wait);
            }
        }
        String code = String.format("%06d", random.nextInt(1_000_000));
        SmsCode row = new SmsCode();
        row.setPhone(phone);
        row.setCode(code);
        row.setScene(scene);
        row.setFailCount(0);
        row.setUsed(0);
        row.setExpireAt(now.plus(cfg.getTtl()));
        row.setCreateTime(now);
        smsCodeMapper.insert(row);
        smsSender.send(phone, code, scene);
        return cfg.isExposeCode() ? code : null;
    }

    /**
     * 校验并消费验证码。用独立事务提交：即使外层业务（注册 / 重置）随后失败回滚，
     * 试错次数也不会被回滚，否则可以无限次试错（安全测试 S9）。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = BizException.class)
    public void verifyAndConsume(String phone, String scene, String code) {
        SmsCode latest = latest(phone, scene);
        if (latest == null || latest.getUsed() == 1) {
            throw codeError("SMS_CODE_INVALID", "验证码已失效，请重新获取");
        }
        if (latest.getExpireAt().isBefore(LocalDateTime.now(clock))) {
            throw codeError("SMS_CODE_EXPIRED", "验证码已过期，请重新获取");
        }
        boolean match = MessageDigest.isEqual(latest.getCode().getBytes(StandardCharsets.UTF_8),
                code.getBytes(StandardCharsets.UTF_8));
        if (!match) {
            int fails = latest.getFailCount() + 1;
            boolean exhausted = fails >= cfg.getMaxFails();
            smsCodeMapper.update(null, new LambdaUpdateWrapper<SmsCode>()
                    .eq(SmsCode::getId, latest.getId())
                    .set(SmsCode::getFailCount, fails)
                    .set(exhausted, SmsCode::getUsed, 1));
            if (exhausted) {
                throw codeError("SMS_CODE_LOCKED", "验证码错误次数过多，请重新获取验证码");
            }
            throw codeError("SMS_CODE_WRONG", "验证码错误");
        }
        smsCodeMapper.update(null, new LambdaUpdateWrapper<SmsCode>()
                .eq(SmsCode::getId, latest.getId())
                .set(SmsCode::getUsed, 1));
    }

    public long ttlSeconds() {
        return cfg.getTtl().toSeconds();
    }

    public long resendSeconds() {
        return cfg.getResendInterval().toSeconds();
    }

    private SmsCode latest(String phone, String scene) {
        return smsCodeMapper.selectOne(new LambdaQueryWrapper<SmsCode>()
                .eq(SmsCode::getPhone, phone)
                .eq(SmsCode::getScene, scene)
                .orderByDesc(SmsCode::getId)
                .last("LIMIT 1"));
    }

    private static BizException codeError(String code, String message) {
        return new BizException(HttpStatus.BAD_REQUEST, code, message);
    }
}
