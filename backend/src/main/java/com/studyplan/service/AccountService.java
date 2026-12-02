package com.studyplan.service;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.studyplan.common.BizException;
import com.studyplan.common.Texts;
import com.studyplan.dto.AccountDtos.AccountView;
import com.studyplan.dto.AccountDtos.ChangePasswordRequest;
import com.studyplan.dto.AccountDtos.ChangePhoneRequest;
import com.studyplan.dto.AccountDtos.DeleteAccountRequest;
import com.studyplan.dto.AuthDtos.LoginResponse;
import com.studyplan.dto.AuthDtos.SmsCodeResponse;
import com.studyplan.entity.ClassMember;
import com.studyplan.entity.Clazz;
import com.studyplan.entity.FileRecord;
import com.studyplan.entity.User;
import com.studyplan.mapper.ClassMemberMapper;
import com.studyplan.mapper.ClazzMapper;
import com.studyplan.mapper.FileRecordMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.service.FileStorageService.ImageType;

/**
 * 账号管理（UC-C-04，三端共用；家长的"管理个人信息"即 UC-P-09 的一部分）：
 * 昵称、头像、修改密码、更换手机号、注销。凡是敏感操作都要再输一次登录密码，错误次数与登录共用一个计数（5 次锁 15 分钟）。
 */
@Service
public class AccountService {

    static final long AVATAR_MAX_BYTES = 2L * 1024 * 1024;
    /** 更换手机号的验证码场景（sms_code.scene 为 VARCHAR，不改表） */
    static final String SCENE_CHANGE_PHONE = "CHANGE_PHONE";

    private final UserMapper userMapper;
    private final ClassMemberMapper memberMapper;
    private final ClazzMapper clazzMapper;
    private final FileRecordMapper fileMapper;
    private final FileStorageService storage;
    private final SmsCodeService smsCodeService;
    private final AuthService authService;
    private final FamilyBindingService bindingService;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public AccountService(UserMapper userMapper, ClassMemberMapper memberMapper, ClazzMapper clazzMapper,
                          FileRecordMapper fileMapper, FileStorageService storage, SmsCodeService smsCodeService,
                          AuthService authService, FamilyBindingService bindingService, PasswordEncoder passwordEncoder,
                          Clock clock) {
        this.userMapper = userMapper;
        this.memberMapper = memberMapper;
        this.clazzMapper = clazzMapper;
        this.fileMapper = fileMapper;
        this.storage = storage;
        this.smsCodeService = smsCodeService;
        this.authService = authService;
        this.bindingService = bindingService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    public AccountView view(Long userId) {
        return toView(userMapper.selectById(userId));
    }

    public AccountView setNickname(Long userId, String nickname) {
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getNickname, nickname.trim()));
        return view(userId);
    }

    // ------------------------------------------------------------------ 头像

    /** 头像：JPG / PNG / WEBP，≤ 2MB；按文件内容判断格式，不信扩展名。图片只有本人能读（与错题原图同一规则） */
    @Transactional
    public AccountView uploadAvatar(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw BizException.badRequest("请选择图片");
        }
        if (file.getSize() > AVATAR_MAX_BYTES) {
            throw BizException.badRequest("头像图片不能超过 2MB");
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw BizException.badRequest("图片读取失败，请重试");
        }
        ImageType type = FileStorageService.detect(bytes);
        if (type == null) {
            throw BizException.badRequest("只支持 JPG / PNG / WEBP 图片");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        FileRecord fr = new FileRecord();
        fr.setOwnerId(userId);
        fr.setBizType("AVATAR");
        fr.setUrl(storage.save(userId, bytes, type.ext));
        fr.setOrigName(Texts.truncate(file.getOriginalFilename(), 128));
        fr.setMimeType(type.mime);
        fr.setSizeBytes((long) bytes.length);
        fr.setRetryCount(0);
        fr.setCreateTime(now);
        fileMapper.insert(fr);
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatar, "/api/files/" + fr.getId()));
        return view(userId);
    }

    public AccountView clearAvatar(Long userId) {
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getAvatar, null));
        return view(userId);
    }

    // ------------------------------------------------------------------ 密码

    /** 改密码：核对原密码 → 新密码不能与原密码相同 → 其他设备的登录全部失效，返回本设备的新登录态 */
    @Transactional(noRollbackFor = BizException.class)
    public LoginResponse changePassword(Long userId, ChangePasswordRequest req) {
        if (!req.newPassword().equals(req.confirmPassword())) {
            throw BizException.badRequest("两次输入的新密码不一致");
        }
        User user = checkPassword(userId, req.oldPassword(), "OLD_PASSWORD_WRONG", "原密码不正确");
        if (passwordEncoder.matches(req.newPassword(), user.getPasswordHash())) {
            throw BizException.badRequest("新密码不能与原密码相同");
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getPasswordHash, passwordEncoder.encode(req.newPassword()))
                .setSql("token_version = token_version + 1")
                .set(User::getPwdUpdateAt, LocalDateTime.now(clock)));
        return authService.issue(userMapper.selectById(userId));
    }

    // ------------------------------------------------------------------ 手机号（UC-C-07 设置项之一）

    public SmsCodeResponse sendPhoneCode(Long userId, String newPhone) {
        User me = userMapper.selectById(userId);
        if (newPhone.equals(me.getPhone())) {
            throw BizException.badRequest("新手机号与当前手机号相同");
        }
        if (activeByPhone(newPhone) != null) {
            throw BizException.conflict("PHONE_REGISTERED", "该手机号已被其他账号使用", null);
        }
        String devCode = smsCodeService.send(newPhone, SCENE_CHANGE_PHONE);
        return new SmsCodeResponse(smsCodeService.ttlSeconds(), smsCodeService.resendSeconds(), devCode);
    }

    /** 换手机号：先核对登录密码，再核对新手机号收到的验证码；登录态保持不变（账号 id 没变） */
    @Transactional(noRollbackFor = BizException.class)
    public AccountView changePhone(Long userId, ChangePhoneRequest req) {
        checkPassword(userId, req.password(), "PASSWORD_WRONG", "登录密码不正确");
        smsCodeService.verifyAndConsume(req.newPhone(), SCENE_CHANGE_PHONE, req.code());
        if (activeByPhone(req.newPhone()) != null) {
            throw BizException.conflict("PHONE_REGISTERED", "该手机号已被其他账号使用", null);
        }
        try {
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getId, userId)
                    .set(User::getPhone, req.newPhone()));
        } catch (DuplicateKeyException e) {
            throw BizException.conflict("PHONE_REGISTERED", "该手机号已被其他账号使用", null);
        }
        return view(userId);
    }

    // ------------------------------------------------------------------ 注销

    /**
     * 注销：核对密码 → 名下还有班级的教师先处理班级 → 不带 confirm 返回 409 CONFIRM_REQUIRED 与后果说明 →
     * 确认后：解除全部家长绑定、退出全部班级、手机号改为墓碑值释放原号码、所有登录态失效；学习数据按逻辑删除保留。
     */
    @Transactional(noRollbackFor = BizException.class)
    public void delete(Long userId, DeleteAccountRequest req) {
        User user = checkPassword(userId, req.password(), "PASSWORD_WRONG", "登录密码不正确");
        if ("TEACHER".equals(user.getRole())) {
            long classes = clazzMapper.selectCount(new LambdaQueryWrapper<Clazz>()
                    .eq(Clazz::getTeacherId, userId)
                    .isNull(Clazz::getDeletedAt));
            if (classes > 0) {
                throw BizException.conflict("HAS_CLASSES", "你名下还有 " + classes + " 个班级，请先解散或交给其他老师后再注销", classes);
            }
        }
        if (!req.confirm()) {
            throw BizException.conflict("CONFIRM_REQUIRED", consequence(user.getRole()), null);
        }
        bindingService.releaseForDeletedUser(user);
        if ("STUDENT".equals(user.getRole())) {
            List<ClassMember> memberships = memberMapper.selectList(new LambdaQueryWrapper<ClassMember>()
                    .eq(ClassMember::getStudentId, userId));
            memberships.forEach(m -> {
                memberMapper.deleteById(m.getId());
                clazzMapper.refreshMemberCount(m.getClazzId());
            });
        }
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getPhone, "D" + userId)
                .set(User::getEmail, "D" + userId)
                .set(User::getAvatar, null)
                .set(User::getDeletedAt, LocalDateTime.now(clock))
                .setSql("token_version = token_version + 1"));
    }

    private static String consequence(String role) {
        return switch (role) {
            case "STUDENT" -> "注销后将退出所有班级、解除与家长的绑定，账号无法再登录，原手机号可重新注册。确认注销？";
            case "PARENT" -> "注销后将解除与所有孩子的绑定，账号无法再登录，原手机号可重新注册。确认注销？";
            default -> "注销后账号无法再登录，原手机号可重新注册。确认注销？";
        };
    }

    // ------------------------------------------------------------------ 内部

    private User checkPassword(Long userId, String password, String code, String message) {
        User user = userMapper.selectById(userId);
        LocalDateTime now = LocalDateTime.now(clock);
        authService.ensureNotLocked(user, now);
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            authService.recordFailure(user, now, code, message);
        }
        if (user.getFailCount() != null && user.getFailCount() > 0) {
            userMapper.update(null, new LambdaUpdateWrapper<User>()
                    .eq(User::getId, userId)
                    .set(User::getFailCount, 0));
        }
        return user;
    }

    private User activeByPhone(String phone) {
        return userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getPhone, phone)
                .isNull(User::getDeletedAt));
    }

    private static AccountView toView(User u) {
        return new AccountView(u.getId(), AuthService.maskPhone(u.getPhone()), u.getRole(), u.getNickname(), u.getAvatar(),
                u.getCreateTime(), u.getLastLoginAt(), u.getPwdUpdateAt());
    }
}
