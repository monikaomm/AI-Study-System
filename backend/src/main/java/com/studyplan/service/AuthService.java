package com.studyplan.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.dto.AuthDtos;
import com.studyplan.dto.AuthDtos.EmailCodeRequest;
import com.studyplan.dto.AuthDtos.EmailCodeResponse;
import com.studyplan.dto.AuthDtos.LoginRequest;
import com.studyplan.dto.AuthDtos.LoginResponse;
import com.studyplan.dto.AuthDtos.RegisterRequest;
import com.studyplan.dto.AuthDtos.ResetPasswordRequest;
import com.studyplan.dto.AuthDtos.SmsCodeRequest;
import com.studyplan.dto.AuthDtos.SmsCodeResponse;
import com.studyplan.dto.AuthDtos.SmsLoginRequest;
import com.studyplan.dto.AuthDtos.UserView;
import com.studyplan.entity.StudentProfile;
import com.studyplan.entity.User;
import com.studyplan.mapper.StudentProfileMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.security.JwtService;
import com.studyplan.security.Role;

/** 注册、登录（密码 / 验证码）、忘记密码（UC-C-01 ~ 03，三端共用） */
@Service
public class AuthService {

    /** 不区分"账号不存在"与"密码错误"，防止账号枚举（UC-C-02 E2） */
    private static final String BAD_CREDENTIALS = "账号或密码错误";

    private final UserMapper userMapper;
    private final StudentProfileMapper profileMapper;
    private final SmsCodeService smsCodeService;
    private final EmailCodeService emailCodeService;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final AppProperties.Login loginCfg;
    private final Clock clock;

    public AuthService(UserMapper userMapper, StudentProfileMapper profileMapper, SmsCodeService smsCodeService,
                       EmailCodeService emailCodeService,
                       PasswordEncoder passwordEncoder, JwtService jwtService, AppProperties props, Clock clock) {
        this.userMapper = userMapper;
        this.profileMapper = profileMapper;
        this.smsCodeService = smsCodeService;
        this.emailCodeService = emailCodeService;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginCfg = props.getLogin();
        this.clock = clock;
    }

    public SmsCodeResponse sendSmsCode(SmsCodeRequest req) {
        boolean registered = findActiveByPhone(req.phone()) != null;
        if ("REGISTER".equals(req.scene()) && registered) {
            throw BizException.conflict("PHONE_REGISTERED", "该手机号已注册，请直接登录", null);
        }
        if (!"REGISTER".equals(req.scene()) && !registered) {
            throw new BizException(HttpStatus.BAD_REQUEST, "PHONE_NOT_REGISTERED", "该手机号未注册");
        }
        String devCode = smsCodeService.send(req.phone(), req.scene());
        return new SmsCodeResponse(smsCodeService.ttlSeconds(), smsCodeService.resendSeconds(), devCode);
    }

    /** 邮箱验证码：用途规则与短信一致（注册要未注册、登录/找回要已注册） */
    public EmailCodeResponse sendEmailCode(EmailCodeRequest req) {
        String email = normalizeEmail(req.email());
        boolean registered = findActiveByEmail(email) != null;
        if ("REGISTER".equals(req.scene()) && registered) {
            throw BizException.conflict("EMAIL_REGISTERED", "该邮箱已注册，请直接登录", null);
        }
        if (!"REGISTER".equals(req.scene()) && !registered) {
            throw new BizException(HttpStatus.BAD_REQUEST, "EMAIL_NOT_REGISTERED", "该邮箱未注册");
        }
        String devCode = emailCodeService.send(email, req.scene());
        return new EmailCodeResponse(emailCodeService.ttlSeconds(), emailCodeService.resendSeconds(), devCode);
    }

    @Transactional
    public LoginResponse register(RegisterRequest req) {
        if (!req.password().equals(req.confirmPassword())) {
            throw BizException.badRequest("两次输入的密码不一致");
        }
        boolean byEmail = req.email() != null && !req.email().isBlank();
        String account = byEmail ? normalizeEmail(req.email()) : req.phone();
        if (account == null || account.isBlank()) {
            throw BizException.badRequest("请输入手机号或邮箱");
        }
        if (byEmail) {
            if (findActiveByEmail(account) != null) {
                throw BizException.conflict("EMAIL_REGISTERED", "该邮箱已注册，请直接登录", null);
            }
            emailCodeService.verifyAndConsume(account, "REGISTER", req.code());
        } else {
            if (!account.matches(AuthDtos.PHONE_REGEX)) {
                throw BizException.badRequest(AuthDtos.PHONE_MSG);
            }
            if (findActiveByPhone(account) != null) {
                throw BizException.conflict("PHONE_REGISTERED", "该手机号已注册，请直接登录", null);
            }
            smsCodeService.verifyAndConsume(account, "REGISTER", req.code());
        }

        Role role = Role.valueOf(req.role());
        User user = new User();
        user.setPhone(byEmail ? null : account);
        user.setEmail(byEmail ? account : null);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole(role.name());
        user.setNickname(blankToNull(req.nickname()));
        user.setStatus(1);
        user.setFailCount(0);
        user.setTokenVersion(1);
        user.setLastLoginAt(LocalDateTime.now(clock));
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException e) {
            // 两个请求同时注册同一账号，唯一键兜底
            throw BizException.conflict("ACCOUNT_REGISTERED", "该账号已注册，请直接登录", null);
        }
        if (role == Role.STUDENT) {
            // 年级、学校可跳过，首次做题前必须补全（UC-S-01）
            StudentProfile profile = new StudentProfile();
            profile.setUserId(user.getId());
            profile.setGrade(blankToNull(req.grade()));
            profile.setSchool(blankToNull(req.school()));
            profileMapper.insert(profile);
        }
        return issue(user);
    }

    /**
     * 空库时创建首个账号（部署时不导入演示数据用，见 BootstrapAccount）：库里已有任何用户（含已注销）就不创建，返回 null。
     * 手机号、密码规则与注册相同；学生同样建一条空档案。
     */
    @Transactional
    public User createInitialAccount(String phone, String password, Role role, String nickname) {
        if (!phone.matches(AuthDtos.PHONE_REGEX)) {
            throw new IllegalArgumentException("BOOTSTRAP_PHONE 需为 11 位手机号");
        }
        if (!password.matches(AuthDtos.PASSWORD_REGEX)) {
            throw new IllegalArgumentException("BOOTSTRAP_PASSWORD 需为 8~20 位、同时含字母和数字、不含空格");
        }
        if (userMapper.selectCount(null) > 0) {
            return null;
        }
        User user = new User();
        user.setPhone(phone);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole(role.name());
        user.setNickname(blankToNull(nickname));
        user.setStatus(1);
        user.setFailCount(0);
        user.setTokenVersion(1);
        userMapper.insert(user);
        if (role == Role.STUDENT) {
            StudentProfile profile = new StudentProfile();
            profile.setUserId(user.getId());
            profileMapper.insert(profile);
        }
        return user;
    }

    /** 不加事务：失败计数必须立即落库，不能随异常回滚 */
    public LoginResponse login(LoginRequest req) {
        LocalDateTime now = LocalDateTime.now(clock);
        User user = findActiveByAccount(req.account());
        if (user == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "BAD_CREDENTIALS", BAD_CREDENTIALS);
        }
        ensureNotLocked(user, now);
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            recordFailure(user, now);
        }
        ensureEnabled(user);
        return loginSucceeded(user, now);
    }

    public LoginResponse loginBySms(SmsLoginRequest req) {
        LocalDateTime now = LocalDateTime.now(clock);
        User user = findActiveByPhone(req.phone());
        if (user == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "PHONE_NOT_REGISTERED", "账号不存在，请先注册");
        }
        ensureNotLocked(user, now);
        smsCodeService.verifyAndConsume(req.phone(), "LOGIN", req.code());
        ensureEnabled(user);
        return loginSucceeded(user, now);
    }

    /** 重置成功后 token_version + 1，所有旧 token 立即失效（UC-C-03 安全测试点） */
    @Transactional
    public void resetPassword(ResetPasswordRequest req) {
        if (!req.newPassword().equals(req.confirmPassword())) {
            throw BizException.badRequest("两次输入的密码不一致");
        }
        boolean byEmail = req.account() != null && req.account().contains("@");
        String account = byEmail ? normalizeEmail(req.account()) : req.account();
        User user = byEmail ? findActiveByEmail(account) : findActiveByPhone(account);
        if (user == null) {
            throw new BizException(HttpStatus.BAD_REQUEST, "ACCOUNT_NOT_REGISTERED", "该账号未注册");
        }
        // 先验验证码再比较新旧密码：否则无需验证码就能拿"新旧相同"的提示去试探原密码
        if (byEmail) {
            emailCodeService.verifyAndConsume(account, "RESET", req.code());
        } else {
            smsCodeService.verifyAndConsume(account, "RESET", req.code());
        }
        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw BizException.badRequest("新密码不能与原密码相同");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getPasswordHash, passwordEncoder.encode(req.newPassword()))
                .setSql("token_version = token_version + 1")
                .set(User::getPwdUpdateAt, LocalDateTime.now(clock))
                .set(User::getFailCount, 0)
                .set(User::getLockedUntil, null));
    }

    public UserView me(Long userId) {
        User user = userMapper.selectById(userId);
        return toView(user);
    }

    void ensureNotLocked(User user, LocalDateTime now) {
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long minutes = Math.max(1, (Duration.between(now, user.getLockedUntil()).toSeconds() + 59) / 60);
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                    "尝试次数过多，请 " + minutes + " 分钟后再试", minutes);
        }
    }

    private void ensureEnabled(User user) {
        if (user.getStatus() == null || user.getStatus() != 1) {
            throw new BizException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "账号已被禁用，请联系管理员");
        }
    }

    /** 连续失败达到上限（默认 5 次）锁定 15 分钟，计数清零（UC-C-02 E3） */
    private void recordFailure(User user, LocalDateTime now) {
        recordFailure(user, now, "BAD_CREDENTIALS", BAD_CREDENTIALS);
    }

    /** 同上，提示语可换（账号设置里核对登录密码时用，与登录共用同一个失败计数） */
    void recordFailure(User user, LocalDateTime now, String code, String message) {
        int fails = (user.getFailCount() == null ? 0 : user.getFailCount()) + 1;
        if (fails >= loginCfg.getMaxFails()) {
            LocalDateTime until = now.plus(loginCfg.getLockDuration());
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getId, user.getId())
                    .set(User::getFailCount, 0)
                    .set(User::getLockedUntil, until));
            long minutes = loginCfg.getLockDuration().toMinutes();
            throw new BizException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                    "尝试次数过多，请 " + minutes + " 分钟后再试", minutes);
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .setSql("fail_count = fail_count + 1"));
        throw new BizException(HttpStatus.BAD_REQUEST, code, message);
    }

    private LoginResponse loginSucceeded(User user, LocalDateTime now) {
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, user.getId())
                .set(User::getFailCount, 0)
                .set(User::getLockedUntil, null)
                .set(User::getLastLoginAt, now));
        return issue(user);
    }

    LoginResponse issue(User user) {
        Role role = Role.valueOf(user.getRole());
        String token = jwtService.issue(user.getId(), role, user.getTokenVersion());
        return new LoginResponse(token, jwtService.ttlSeconds(), role.homePath(), toView(user));
    }

    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }

    /** 账号既可能是手机号也可能是邮箱：带 @ 的按邮箱查 */
    private User findActiveByAccount(String account) {
        if (account == null || account.isBlank()) {
            return null;
        }
        String a = account.trim();
        return a.contains("@") ? findActiveByEmail(normalizeEmail(a)) : findActiveByPhone(a);
    }

    private User findActiveByEmail(String email) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getEmail, email)
                .isNull(User::getDeletedAt));
    }

    private User findActiveByPhone(String phone) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getPhone, phone)
                .isNull(User::getDeletedAt));
    }

    private static UserView toView(User user) {
        return new UserView(user.getId(), maskPhone(user.getPhone()), maskEmail(user.getEmail()),
                user.getRole(), user.getNickname());
    }

    public static String maskPhone(String phone) {
        if (phone == null || phone.length() != 11) {
            return phone;
        }
        return phone.substring(0, 3) + "****" + phone.substring(7);
    }

    /** 邮箱也打码：只露首字母与域名 */
    public static String maskEmail(String email) {
        if (email == null || !email.contains("@")) {
            return email;
        }
        int at = email.indexOf('@');
        String head = email.substring(0, Math.min(1, at));
        return head + "***" + email.substring(at);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
