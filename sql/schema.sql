-- =============================================================================
-- AI 智能错题整理与个性化学习方案生成系统 —— 数据库建表脚本
-- 团队：xxx（xxx、xxx、xxx、xxx）　数据库：MySQL 8.0　字符集：utf8mb4
--
-- 用途：
--   1) 实验三交付物（ER 图 + 建表 SQL）——可用研构等工具反向生成 ER 图
--   2) 实验五~六开发时的本地数据库
--   3) 后端实体类（JPA / MyBatis-Plus）的依据
--
-- 约定：
--   · 主键统一 BIGINT UNSIGNED AUTO_INCREMENT
--   · 时间统一 DATETIME，create_time / update_time 由应用或默认值维护
--   · 逻辑删除统一 deleted_at（NULL = 未删除），便于实验八前的数据恢复
--   · 状态类字段用 TINYINT + 注释说明取值，不建枚举表，降低实现复杂度
--   · 外键全部显式声明，方便 ER 工具识别关系
--
-- 执行顺序：create-database.sql（仅首次建库）→ 本文件 → seed.sql
--   本文件不含建库 / 删库 / USE 语句：执行时由客户端指定目标库，
--   例如 mysql -u root -p study_plan < schema.sql。
--   这样在云数据库（库已由平台创建、账号无建库权限）上也能直接执行。
--   注意：本文件对 30 张表执行 DROP TABLE IF EXISTS 后重建，会清空表内数据。
--
-- 修订（2026-10-16，实验三 / 冲刺前定稿）：
--   1) 移除开头的 DROP DATABASE / CREATE DATABASE / USE（避免误删整库，适配云数据库）
--   2) user.phone 放宽到 VARCHAR(20)：注销时改写为墓碑值以释放原手机号
--   3) wrong_question 补外键 fk_wq_file（原图）与 fk_wq_merged（合并来源）
--   4) wrong_category.chapter 改为 NOT NULL DEFAULT '未分类'（NULL 会让唯一键失效、计数重复）
--   5) answer_record 增加唯一键 uk_ar_batch_q(batch_no, question_id)，在库层保证提交幂等
-- =============================================================================

SET NAMES utf8mb4;
-- 严格模式 + 禁止零日期，避免"插入了非法日期却只报警告"的坑
SET SESSION sql_mode = 'STRICT_TRANS_TABLES,NO_ZERO_IN_DATE,NO_ZERO_DATE,ERROR_FOR_DIVISION_BY_ZERO,NO_ENGINE_SUBSTITUTION';
SET FOREIGN_KEY_CHECKS = 0;

-- 重建前先删除旧表（仅限本系统的 30 张表），使脚本可重复执行
DROP TABLE IF EXISTS
  `exam_score`,
  `exam`,
  `ai_config`,
  `email_code`,
  `sms_code`,
  `notification`,
  `message`,
  `session_member`,
  `session`,
  `qa_record`,
  `answer_record`,
  `paper_question`,
  `paper_student`,
  `paper`,
  `plan_checkin`,
  `plan_task`,
  `study_plan`,
  `report`,
  `wrong_category`,
  `wrong_question`,
  `file_record`,
  `question_kp`,
  `question_audit`,
  `question`,
  `knowledge_point`,
  `subject`,
  `class_member`,
  `class_join_request`,
  `clazz`,
  `teacher_subject`,
  `user_visibility`,
  `family_binding`,
  `student_profile`,
  `user`;

-- =============================================================================
-- 一、账号与用户（三端共用一套账号体系，仅 role 不同）
-- =============================================================================

-- 用户表：学生 / 教师 / 家长 / 管理员共用
CREATE TABLE `user` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `phone`         VARCHAR(20)         NULL                COMMENT '手机号（登录账号之一，全局唯一；注销时改写为墓碑值 D+用户ID 以释放原号码）',
  `email`         VARCHAR(128)        NULL                COMMENT '邮箱（登录账号之一，全局唯一；注销时改写成墓碑值）',
  `password_hash` VARCHAR(100)    NOT NULL                COMMENT '密码哈希（BCrypt 加盐，禁止明文）',
  `role`          VARCHAR(16)     NOT NULL                COMMENT '角色：STUDENT 学生 / TEACHER 教师 / PARENT 家长 / ADMIN 管理员',
  `nickname`      VARCHAR(32)         NULL                COMMENT '昵称',
  `avatar`        VARCHAR(255)        NULL                COMMENT '头像图片地址',
  `status`        TINYINT         NOT NULL DEFAULT 1      COMMENT '账号状态：1 正常 / 0 禁用',
  `fail_count`    INT             NOT NULL DEFAULT 0      COMMENT '连续登录失败次数（达 5 次锁定 15 分钟）',
  `locked_until`  DATETIME            NULL                COMMENT '锁定截止时间，NULL 表示未锁定',
  `token_version` INT             NOT NULL DEFAULT 1      COMMENT 'JWT 版本号：重置密码 / 注销时 +1，令所有旧 token 失效（UC-C-03 要求）',
  `pwd_update_at` DATETIME            NULL                COMMENT '最近修改密码时间（用于"新密码不能与原密码相同"校验）',
  `last_login_at` DATETIME            NULL                COMMENT '最近登录时间',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted_at`    DATETIME            NULL                COMMENT '逻辑删除时间，NULL 表示未删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_phone` (`phone`),
  UNIQUE KEY `uk_user_email` (`email`),
  KEY `idx_user_role` (`role`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表（学生 / 教师 / 家长 / 管理员共用）';

-- 老师自带的 AI 接口配置（密钥加密存储）
CREATE TABLE `ai_config` (
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`      BIGINT UNSIGNED NOT NULL                COMMENT '归属老师',
    `provider`     VARCHAR(32)     NOT NULL                COMMENT 'deepseek / dashscope / custom',
    `endpoint`     VARCHAR(255)        NULL                COMMENT '接口地址；空则按 provider 取默认值',
    `api_key_enc`  VARCHAR(512)        NULL                COMMENT 'AES-GCM 加密后的密钥，禁止明文',
    `model`        VARCHAR(64)         NULL                COMMENT '文本模型',
    `vision_model` VARCHAR(64)         NULL                COMMENT '视觉模型',
    `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_config_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='老师自带的 AI 接口配置';

-- 考试成绩：老师手工录入的考试分数（与做题记录互补）
CREATE TABLE `exam` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `clazz_id`    BIGINT UNSIGNED NOT NULL                COMMENT '班级',
    `subject_id`  BIGINT UNSIGNED NOT NULL                COMMENT '科目',
    `name`        VARCHAR(64)     NOT NULL                COMMENT '考试名称',
    `exam_date`   DATE            NOT NULL                COMMENT '考试日期',
    `full_score`  INT             NOT NULL DEFAULT 100    COMMENT '满分',
    `created_by`  BIGINT UNSIGNED NOT NULL                COMMENT '录入老师',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted_at`  DATETIME            NULL                COMMENT '逻辑删除时间，NULL 表示未删除',
    PRIMARY KEY (`id`),
    KEY `idx_exam_clazz` (`clazz_id`, `subject_id`, `exam_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试成绩（老师手工录入）';

CREATE TABLE `exam_score` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `exam_id`     BIGINT UNSIGNED NOT NULL                COMMENT '考试',
    `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '学生',
    `score`       DECIMAL(5,1)    NOT NULL                COMMENT '得分（允许一位小数）',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_exam_student` (`exam_id`, `student_id`),
    KEY `idx_exam_score_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试成绩明细（一人一条）';

-- 邮箱验证码：规则与 sms_code 一致，只是通道换成邮件
CREATE TABLE `email_code` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `email`       VARCHAR(128)    NOT NULL                COMMENT '接收邮箱',
    `code`        CHAR(6)         NOT NULL                COMMENT '6 位数字验证码',
    `scene`       VARCHAR(16)     NOT NULL                COMMENT '用途：REGISTER / LOGIN / RESET',
    `fail_count`  INT             NOT NULL DEFAULT 0      COMMENT '已试错次数，达上限作废',
    `expire_at`   DATETIME        NOT NULL                COMMENT '过期时间',
    `used`        TINYINT         NOT NULL DEFAULT 0      COMMENT '是否已使用：1 已用 / 0 未用',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_email_code_target` (`email`, `scene`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='邮箱验证码';

-- 学生档案：仅学生角色有记录
CREATE TABLE `student_profile` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '档案ID',
  `user_id`       BIGINT UNSIGNED NOT NULL                COMMENT '关联用户ID（学生）',
  `real_name`     VARCHAR(32)         NULL                COMMENT '真实姓名',
  `student_no`    VARCHAR(32)         NULL                COMMENT '学号（家长可凭学号绑定孩子，UC-P-02）',
  `grade`         VARCHAR(16)         NULL                COMMENT '年级，如 七年级 / 高二（注册时可跳过，首次做题前必填）',
  `school`        VARCHAR(64)         NULL                COMMENT '学校名称',
  `gender`        TINYINT             NULL                COMMENT '性别：1 男 / 2 女 / NULL 未填',
  `birth_date`    DATE                NULL                COMMENT '出生日期（用于未成年数据合规判断）',
  `parent_hint`   VARCHAR(32)         NULL                COMMENT '家长绑定用提示语（可选，便于家长确认是哪个孩子）',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_profile_user` (`user_id`),
  CONSTRAINT `fk_profile_user` FOREIGN KEY (`user_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学生档案表';

-- 家庭关系：家长与学生的绑定关系，1 名学生最多 3 位家长
CREATE TABLE `family_binding` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '绑定ID',
  `parent_id`        BIGINT UNSIGNED NOT NULL                COMMENT '家长用户ID',
  `student_id`       BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `relation`         VARCHAR(16)         NULL                COMMENT '关系：父亲 / 母亲 / 祖辈 / 其他监护人（可不填）',
  `relation_remark`  VARCHAR(32)         NULL                COMMENT '关系备注，如"张三的妈妈"（教师家校沟通选人时用于区分，UC-T-12）',
  `status`           VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING 待学生确认 / BOUND 已绑定 / REJECTED 已拒绝 / UNBOUND 已解绑 / EXPIRED 超时失效',
  `visibility_scope` JSON                NULL                COMMENT '家长可见范围：{"wrong":true,"report":true,"plan":true,"qa":false}，NULL 表示默认全开（UC-C-07 设置与隐私）',
  `apply_at`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请发起时间',
  `expire_at`        DATETIME            NULL                COMMENT '申请失效时间（申请后 24 小时，UC-P-02 E4）',
  `bound_at`         DATETIME            NULL                COMMENT '绑定成功时间',
  `unbind_at`        DATETIME            NULL                COMMENT '解绑时间',
  `reject_reason`    VARCHAR(64)         NULL                COMMENT '拒绝原因（选填）',
  `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_binding` (`parent_id`, `student_id`),
  KEY `idx_binding_parent` (`parent_id`),
  KEY `idx_binding_student` (`student_id`, `status`),
  CONSTRAINT `fk_binding_parent`  FOREIGN KEY (`parent_id`)  REFERENCES `user` (`id`),
  CONSTRAINT `fk_binding_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='家庭关系表（家长-学生绑定，上限 3 位家长/学生）';

-- 用户隐私设置：学生可逐项控制对家长可见的学情范围（UC-C-07）
CREATE TABLE `user_visibility` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `student_id`   BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `parent_id`    BIGINT UNSIGNED     NULL                COMMENT '指定家长ID；NULL 表示对该生所有家长的默认设置',
  `scope_json`   JSON            NOT NULL                COMMENT '可见范围：{"wrong":true,"report":true,"plan":true,"qa":true}，false 表示不开放该部分',
  `parent_key`   BIGINT UNSIGNED AS (IFNULL(`parent_id`, 0)) STORED NOT NULL COMMENT '唯一键专用：parent_id 为 NULL 时取 0（自动生成，勿写入）',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  -- 唯一键第二列不能可为空：① NULL 互不相等，同一学生会出现多条"默认设置"；
  -- ② MySQL 26.7 实测：外键列开头的首个索引若第二列可为空，该外键不生效（fk_visibility_student 曾放行不存在的学生）
  UNIQUE KEY `uk_visibility` (`student_id`, `parent_key`),
  KEY `idx_visibility_parent` (`parent_id`),
  CONSTRAINT `fk_visibility_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_visibility_parent`  FOREIGN KEY (`parent_id`)  REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学情可见范围设置表（UC-C-07）';

-- 教师任教信息：教师注册需选任教学科与学校，教师可教多个学科（UC-T-01）
CREATE TABLE `teacher_subject` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `teacher_id`  BIGINT UNSIGNED NOT NULL                COMMENT '教师用户ID',
  `subject_id`  BIGINT UNSIGNED NOT NULL                COMMENT '任教学科ID',
  `school`      VARCHAR(64)         NULL                COMMENT '任教学校（学校不在列表时可手填）',
  `cert_status` TINYINT         NOT NULL DEFAULT 0      COMMENT '教师资格证明审核状态：0 未提交 / 1 待审核 / 2 通过 / 3 拒绝（P2）',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_teacher_subject` (`teacher_id`, `subject_id`),
  KEY `idx_ts_subject` (`subject_id`),
  CONSTRAINT `fk_ts_teacher` FOREIGN KEY (`teacher_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_ts_subject` FOREIGN KEY (`subject_id`) REFERENCES `subject` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='教师任教学科表（UC-T-01）';

-- 班级
CREATE TABLE `clazz` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '班级ID',
  `name`          VARCHAR(32)     NOT NULL                COMMENT '班级名称（不超过 20 字）',
  `school`        VARCHAR(64)         NULL                COMMENT '学校归属，由管理员维护',
  `grade`         VARCHAR(16)         NULL                COMMENT '年级',
  `teacher_id`    BIGINT UNSIGNED NOT NULL                COMMENT '班主任/任课教师用户ID',
  `subject_id`    BIGINT UNSIGNED     NULL                COMMENT '班级对应学科（分层作业按学科组卷时用）',
  `invite_code`   VARCHAR(8)      NOT NULL                COMMENT '班级邀请码（6 位，学生凭码加入，唯一）',
  `member_count`  INT             NOT NULL DEFAULT 0      COMMENT '成员数缓存（发布作业时校验"班级无学生"用，UC-T-07 E1）',
  `code_reset_at` DATETIME            NULL                COMMENT '邀请码最近重置时间',
  `status`        TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：1 正常 / 0 已归档',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted_at`    DATETIME            NULL                COMMENT '逻辑删除时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_clazz_invite` (`invite_code`),
  KEY `idx_clazz_teacher` (`teacher_id`),
  CONSTRAINT `fk_clazz_teacher` FOREIGN KEY (`teacher_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_clazz_subject` FOREIGN KEY (`subject_id`) REFERENCES `subject` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级表';

-- 班级加入申请：学生凭邀请码申请，教师通过/拒绝（UC-T-02 待确认列表）
CREATE TABLE `class_join_request` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '申请ID',
  `clazz_id`    BIGINT UNSIGNED NOT NULL                COMMENT '目标班级ID',
  `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '申请学生用户ID',
  `status`      VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING 待确认 / APPROVED 已通过 / REJECTED 已拒绝',
  `reason`      VARCHAR(64)         NULL                COMMENT '拒绝原因（选填）',
  `apply_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '申请时间',
  `handle_at`   DATETIME            NULL                COMMENT '教师处理时间',
  `handler_id`  BIGINT UNSIGNED     NULL                COMMENT '处理人（教师）用户ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_join_request` (`clazz_id`, `student_id`, `status`),
  KEY `idx_jr_student` (`student_id`),
  CONSTRAINT `fk_jr_clazz`   FOREIGN KEY (`clazz_id`)   REFERENCES `clazz` (`id`),
  CONSTRAINT `fk_jr_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_jr_handler` FOREIGN KEY (`handler_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级加入申请表（UC-T-02）';

-- 班级成员：一名学生可加入多个班级（走班），同一班级只一条记录
CREATE TABLE `class_member` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `clazz_id`     BIGINT UNSIGNED NOT NULL                COMMENT '班级ID',
  `student_id`   BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `join_status`  TINYINT         NOT NULL DEFAULT 1      COMMENT '加入状态：1 已通过 / 0 待教师确认',
  `wrong_count`  INT             NOT NULL DEFAULT 0      COMMENT '该生在本班的错题数缓存（教师成员名单展示，UC-T-02）',
  `active_at`    DATETIME            NULL                COMMENT '最近活跃时间（教师成员名单展示"最近活跃"）',
  `joined_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_member` (`clazz_id`, `student_id`),
  KEY `idx_member_student` (`student_id`),
  CONSTRAINT `fk_member_clazz`   FOREIGN KEY (`clazz_id`)   REFERENCES `clazz` (`id`),
  CONSTRAINT `fk_member_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='班级成员表';

-- =============================================================================
-- 二、题库与知识点
-- =============================================================================

-- 科目（放在最前：教师任教、班级、题目、错题都要引用它）
CREATE TABLE `subject` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '科目ID',
  `name`        VARCHAR(16)     NOT NULL                COMMENT '科目名称，如 数学 / 语文 / 英语',
  `grade_range` VARCHAR(32)         NULL                COMMENT '适用年级范围，如 初中 / 高中 / 全学段',
  `sort_no`     INT             NOT NULL DEFAULT 0      COMMENT '排序号',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_subject_name` (`name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='科目表';

-- 知识点（树形结构，用于弱项诊断与学习方案）
CREATE TABLE `knowledge_point` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '知识点ID',
  `subject_id`  BIGINT UNSIGNED NOT NULL                COMMENT '所属科目ID',
  `parent_id`   BIGINT UNSIGNED     NULL                COMMENT '上级知识点ID，NULL 表示顶层',
  `name`        VARCHAR(64)     NOT NULL                COMMENT '知识点名称',
  `level`       TINYINT         NOT NULL DEFAULT 1      COMMENT '层级：1 章节 / 2 小节 / 3 具体知识点',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_kp_subject` (`subject_id`),
  KEY `idx_kp_parent` (`parent_id`),
  CONSTRAINT `fk_kp_subject` FOREIGN KEY (`subject_id`) REFERENCES `subject` (`id`),
  CONSTRAINT `fk_kp_parent`  FOREIGN KEY (`parent_id`)  REFERENCES `knowledge_point` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='知识点表（树形）';

-- 题目
CREATE TABLE `question` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '题目ID',
  `subject_id`    BIGINT UNSIGNED NOT NULL                COMMENT '所属科目ID',
  `kp_id`         BIGINT UNSIGNED     NULL                COMMENT '主知识点ID（取 question_kp 的第一条，便于按章节统计与筛选）',
  `chapter`       VARCHAR(64)         NULL                COMMENT '章节名称（取知识点顶层名称，错题分类统计用）',
  `type`          VARCHAR(16)     NOT NULL                COMMENT '题型：CHOICE 单选 / MULTI 多选 / FILL 填空 / SUBJECTIVE 主观',
  `difficulty`    TINYINT         NOT NULL DEFAULT 3      COMMENT '难度：1~5，5 最难',
  `stem`          TEXT            NOT NULL                COMMENT '题干内容',
  `image_url`     VARCHAR(255)        NULL                COMMENT '题干配图地址（拍照录题时存原图）',
  `options`       VARCHAR(512)        NULL                COMMENT '选项，JSON 数组，选择题使用',
  `answer`        VARCHAR(512)    NOT NULL                COMMENT '标准答案',
  `analysis`      TEXT                NULL                COMMENT '答案解析',
  `source`        VARCHAR(16)     NOT NULL DEFAULT 'PUBLIC' COMMENT '来源：PUBLIC 公共题源 / CLASS 教师自建班级题库 / UPLOAD 用户上传',
  `audit_status`  TINYINT         NOT NULL DEFAULT 1      COMMENT '审核状态：1 未审核可用 / 2 审核通过 / 0 审核拒绝（管理员审核为 P2）',
  `creator_id`    BIGINT UNSIGNED     NULL                COMMENT '创建者用户ID，公共题源为 NULL',
  `clazz_id`      BIGINT UNSIGNED     NULL                COMMENT '所属班级ID，source=CLASS 时必填',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted_at`    DATETIME            NULL                COMMENT '逻辑删除时间',
  PRIMARY KEY (`id`),
  KEY `idx_question_subject` (`subject_id`, `type`, `difficulty`),
  KEY `idx_question_source` (`source`, `clazz_id`),
  KEY `idx_question_creator` (`creator_id`),
  KEY `idx_question_kp` (`kp_id`),
  CONSTRAINT `fk_question_subject` FOREIGN KEY (`subject_id`) REFERENCES `subject` (`id`),
  CONSTRAINT `fk_question_kp`      FOREIGN KEY (`kp_id`)      REFERENCES `knowledge_point` (`id`),
  CONSTRAINT `fk_question_creator` FOREIGN KEY (`creator_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_question_clazz`   FOREIGN KEY (`clazz_id`)   REFERENCES `clazz` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目表';

-- 题目审核记录：教师上传 → 管理员审核（UC-T-10 / UC-C-08，P2 但表先建好）
CREATE TABLE `question_audit` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '审核记录ID',
  `question_id`  BIGINT UNSIGNED NOT NULL                COMMENT '被审核题目ID',
  `submitter_id` BIGINT UNSIGNED NOT NULL                COMMENT '提交人（教师）用户ID',
  `auditor_id`   BIGINT UNSIGNED     NULL                COMMENT '审核人（管理员）用户ID，待审核时为空',
  `status`       VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT '审核状态：PENDING 待审核 / APPROVED 通过 / REJECTED 拒绝',
  `opinion`      VARCHAR(255)        NULL                COMMENT '审核意见',
  `submit_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  `audit_at`     DATETIME            NULL                COMMENT '审核时间',
  PRIMARY KEY (`id`),
  KEY `idx_qa_question` (`question_id`),
  KEY `idx_qa_status` (`status`, `submit_at`),
  CONSTRAINT `fk_qa_question`  FOREIGN KEY (`question_id`)  REFERENCES `question` (`id`),
  CONSTRAINT `fk_qa_submitter` FOREIGN KEY (`submitter_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_qa_auditor`   FOREIGN KEY (`auditor_id`)   REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目审核记录表（UC-T-10）';

-- 题目-知识点关联（多对多拆表）
CREATE TABLE `question_kp` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `question_id` BIGINT UNSIGNED NOT NULL                COMMENT '题目ID',
  `kp_id`       BIGINT UNSIGNED NOT NULL                COMMENT '知识点ID',
  `is_primary`  TINYINT         NOT NULL DEFAULT 0      COMMENT '是否主知识点：1 是（一道题一个主知识点）/ 0 否',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_question_kp` (`question_id`, `kp_id`),
  KEY `idx_qkp_kp` (`kp_id`),
  CONSTRAINT `fk_qkp_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`),
  CONSTRAINT `fk_qkp_kp`       FOREIGN KEY (`kp_id`)       REFERENCES `knowledge_point` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='题目-知识点关联表';

-- 文件表：错题图片 / 题图 / 头像等（UC-S-05 拍照录题的图片存储与越权防护、E8 上传失败）
CREATE TABLE `file_record` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '文件ID',
  `owner_id`      BIGINT UNSIGNED NOT NULL                COMMENT '上传者用户ID（图片路径与用户绑定，禁止跨用户访问）',
  `biz_type`      VARCHAR(16)     NOT NULL                COMMENT '业务类型：WRONG_PHOTO 错题照片 / QUESTION_IMG 题目配图 / AVATAR 头像 / IMPORT 批量导入文件',
  `url`           VARCHAR(255)    NOT NULL                COMMENT '存储路径或访问地址',
  `orig_name`     VARCHAR(128)        NULL                COMMENT '原始文件名（批量导入时用于回显）',
  `mime_type`     VARCHAR(64)         NULL                COMMENT 'MIME 类型：image/jpeg、image/png、image/webp',
  `size_bytes`    BIGINT              NULL                COMMENT '文件大小（字节），用于校验单张 ≤ 10MB',
  `batch_id`      VARCHAR(40)         NULL                COMMENT '同一批上传的分组ID（单次最多 9 张）',
  `retry_count`   INT             NOT NULL DEFAULT 0      COMMENT 'OCR 识别重试次数（最多 3 次）',
  `next_retry_at` DATETIME            NULL                COMMENT '下次重试时间（OCR 超时/不可用时进重试队列，UC-S-05 E2）',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '上传时间',
  PRIMARY KEY (`id`),
  KEY `idx_file_owner` (`owner_id`, `biz_type`),
  KEY `idx_file_batch` (`batch_id`),
  KEY `idx_file_retry` (`next_retry_at`),
  CONSTRAINT `fk_file_owner` FOREIGN KEY (`owner_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='文件表（图片 / 导入文件，含 OCR 重试队列）';

-- =============================================================================
-- 三、错题与学情（本系统的核心）
-- =============================================================================

-- 错题本：学生所有错题，来源含拍照录题 / 考试 / 手动
CREATE TABLE `wrong_question` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '错题ID',
  `student_id`       BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `question_id`      BIGINT UNSIGNED     NULL                COMMENT '关联题目ID，识别未确认时可为空',
  `subject_id`       BIGINT UNSIGNED     NULL                COMMENT '科目ID（冗余，便于按科目统计；知识点未标注时也可为空）',
  `kp_id`            BIGINT UNSIGNED     NULL                COMMENT '知识点ID，未标注时为 NULL（UI 归入"未分类"，UC-S-08 E2）',
  `question_type`    VARCHAR(16)         NULL                COMMENT '题型（冗余，错题分类统计的三个维度之一：科目 / 题型 / 章节）',
  `chapter`          VARCHAR(64)         NULL                COMMENT '章节名称（冗余，取知识点顶层名称）',
  `source`           VARCHAR(16)     NOT NULL DEFAULT 'PHOTO' COMMENT '来源：PHOTO 拍照录题 / EXAM 做题答错 / MANUAL 手动录入',
  `image_url`        VARCHAR(255)        NULL                COMMENT '错题原图地址',
  `file_id`          BIGINT UNSIGNED     NULL                COMMENT '关联 file_record.id（原图，用于重试队列与越权校验）',
  `stem_snapshot`    TEXT                NULL                COMMENT '题干快照（原题下架后仍可查看，UC-S-04 E5）',
  `my_answer`        VARCHAR(512)        NULL                COMMENT '我的错误答案',
  `correct_answer`   VARCHAR(512)        NULL                COMMENT '正确答案',
  `recognize_status` TINYINT         NOT NULL DEFAULT 0      COMMENT '识别状态：0 待确认 / 1 已确认（未确认不写入正式错题本）',
  `retry_count`      INT             NOT NULL DEFAULT 0      COMMENT 'OCR 重试次数（降级手动录入前最多 3 次，UC-S-05 E2）',
  `wrong_reason`     VARCHAR(32)         NULL                COMMENT '错因标签：概念不清 / 计算失误 / 审题错误 / 其他',
  `mastery`          DECIMAL(4,3)    NOT NULL DEFAULT 0.000  COMMENT '掌握度 0.000~1.000，由重做正确率与时间衰减计算',
  `mastery_status`   TINYINT         NOT NULL DEFAULT 0      COMMENT '掌握状态：0 未掌握 / 1 复习中 / 2 已掌握（错题本筛选维度）',
  `repeat_count`     INT             NOT NULL DEFAULT 1      COMMENT '同一题重复答错次数',
  `merged_from_id`   BIGINT UNSIGNED     NULL                COMMENT '若由重复错题合并而来，记录被合并的那条错题ID（UC-S-05 E5 / UC-S-04 合并）',
  `first_at`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '首次加入时间',
  `last_review_at`   DATETIME            NULL                COMMENT '最近复习时间',
  `create_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted_at`       DATETIME            NULL                COMMENT '逻辑删除时间（保留 30 天可恢复）',
  PRIMARY KEY (`id`),
  -- 外键专用单列索引，必须排在下面以 student_id 开头的组合索引之前：
  -- MySQL 26.7 实测，外键会挂到首个以该列开头的索引上，若其第二列可为空（如 deleted_at），外键不生效
  KEY `idx_wq_student_fk` (`student_id`),
  KEY `idx_wq_student` (`student_id`, `deleted_at`),
  KEY `idx_wq_student_subject` (`student_id`, `subject_id`),
  KEY `idx_wq_student_kp` (`student_id`, `kp_id`),
  KEY `idx_wq_question` (`question_id`),
  KEY `idx_wq_mastery` (`student_id`, `mastery_status`),
  KEY `idx_wq_file` (`file_id`),
  KEY `idx_wq_merged` (`merged_from_id`),
  CONSTRAINT `fk_wq_student`  FOREIGN KEY (`student_id`)  REFERENCES `user` (`id`),
  CONSTRAINT `fk_wq_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`),
  CONSTRAINT `fk_wq_subject`  FOREIGN KEY (`subject_id`)  REFERENCES `subject` (`id`),
  CONSTRAINT `fk_wq_kp`       FOREIGN KEY (`kp_id`)       REFERENCES `knowledge_point` (`id`),
  CONSTRAINT `fk_wq_file`     FOREIGN KEY (`file_id`)     REFERENCES `file_record` (`id`),
  CONSTRAINT `fk_wq_merged`   FOREIGN KEY (`merged_from_id`) REFERENCES `wrong_question` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='错题表（错题本）';

-- 错题分类统计：按 科目 × 题型 聚合，供错题本分类页与弱项分析快速读取
CREATE TABLE `wrong_category` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `subject_id`  BIGINT UNSIGNED NOT NULL                COMMENT '科目ID',
  `type`        VARCHAR(16)     NOT NULL                COMMENT '题型：CHOICE / MULTI / FILL / SUBJECTIVE',
  `chapter`     VARCHAR(64)     NOT NULL DEFAULT '未分类' COMMENT '章节（取知识点顶层名称；未标注知识点时为"未分类"，不用 NULL 以免唯一键失效）',
  `cnt`         INT             NOT NULL DEFAULT 0      COMMENT '错题数量',
  `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '统计更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_wc` (`student_id`, `subject_id`, `type`, `chapter`),
  KEY `idx_wc_student` (`student_id`),
  CONSTRAINT `fk_wc_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_wc_subject` FOREIGN KEY (`subject_id`) REFERENCES `subject` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='错题分类统计表';

-- 学情报告：个人报告 / 班级报告
CREATE TABLE `report` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '报告ID',
  `owner_id`       BIGINT UNSIGNED NOT NULL                COMMENT '归属ID：个人报告为学生ID，班级报告为班级ID',
  `type`           VARCHAR(16)     NOT NULL                COMMENT '报告类型：PERSONAL 个人 / CLASS 班级',
  `period`         VARCHAR(16)     NOT NULL                COMMENT '统计周期：WEEK 本周 / MONTH 本月 / ALL 全部',
  `period_start`   DATETIME            NULL                COMMENT '统计开始时间（包含），NULL 为不限',
  `period_end`     DATETIME            NULL                COMMENT '统计结束时间（不包含）',
  `scheduled_key`  VARCHAR(16)         NULL                COMMENT '定时周报唯一周次，手动报告为NULL',
  `error_total`    INT             NOT NULL DEFAULT 0      COMMENT '周期内错误次数，与新增错题数分开',
  `wrong_total`    INT             NOT NULL DEFAULT 0      COMMENT '错题总数',
  `total_cnt`      INT             NOT NULL DEFAULT 0      COMMENT '周期内作答总题数',
  `correct_rate`   DECIMAL(5,2)        NULL                COMMENT '正确率（百分比，0.00~100.00）',
  `weak_snapshot`  JSON                NULL                COMMENT '薄弱知识点快照：[{kpId,kpName,cnt,mastery}]',
  `suggestion`     TEXT                NULL                COMMENT '系统给出的提升建议（可追溯到具体知识点）',
  `teacher_comment` VARCHAR(512)       NULL                COMMENT '教师评语（家校沟通/周报展示，UC-T-12、UC-P-04）',
  `teacher_comment_author_id` BIGINT UNSIGNED NULL         COMMENT '评语作者 ID；旧评语可能未知',
  `plan_rate`      DECIMAL(5,2)        NULL                COMMENT '方案完成率（百分比，家长周报展示）',
  `generated_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '生成时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_report_scheduled` (`owner_id`, `type`, `scheduled_key`),
  KEY `idx_report_owner` (`owner_id`, `type`, `period`),
  KEY `idx_report_time` (`generated_at`),
  CONSTRAINT `fk_report_owner` FOREIGN KEY (`owner_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学情报告表（个人 / 班级，家长周报数据来源）';

-- 学习方案：按周生成
CREATE TABLE `study_plan` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '方案ID',
  `student_id`     BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `period`         VARCHAR(16)     NOT NULL                COMMENT '方案周期，如 2026-W37',
  `goal`           VARCHAR(255)        NULL                COMMENT '方案目标描述',
  `daily_min`      INT             NOT NULL DEFAULT 30     COMMENT '每日计划时长（分钟），范围 10~120',
  `creator_type`   VARCHAR(8)      NOT NULL DEFAULT 'AI'   COMMENT '方案来源：AI 系统生成 / MANUAL 学生手动调整（UC-S-09 第 5 步）',
  `deferred_kps`   VARCHAR(255)        NULL                COMMENT '本次未排入、顺延到下周的弱项知识点ID（逗号分隔，UC-S-09 E2 弱项>7 个时）',
  `adjust_request` VARCHAR(512)        NULL                COMMENT '学生/家长提出的方案调整申请内容（UC-S-10、UC-P-06 向教师提建议）',
  `adjust_reply`   VARCHAR(512)        NULL                COMMENT '教师对调整申请的回复',
  `adjust_teacher_id` BIGINT UNSIGNED NULL                COMMENT '回复教师ID（保留历史，不做级联删除）',
  `adjust_requested_at` DATETIME(6)   NULL                COMMENT '调整申请时间（微秒版本，防止并发覆盖）',
  `adjust_replied_at` DATETIME        NULL                COMMENT '教师回复时间',
  `status`         TINYINT         NOT NULL DEFAULT 1      COMMENT '状态：1 进行中 / 2 已完成 / 0 已放弃',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_plan_student` (`student_id`, `status`),
  CONSTRAINT `fk_plan_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习方案表（按周）';

-- 方案任务：方案下的每日任务，绑定知识点
CREATE TABLE `plan_task` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '任务ID',
  `plan_id`      BIGINT UNSIGNED NOT NULL                COMMENT '所属方案ID',
  `kp_id`        BIGINT UNSIGNED NOT NULL                COMMENT '针对的知识点ID',
  `seq_no`       INT             NOT NULL DEFAULT 1      COMMENT '当日任务顺序号（每日推荐排序）',
  `task_type`    VARCHAR(16)     NOT NULL DEFAULT 'PRACTICE' COMMENT '任务类型：PRACTICE 练习 / REVIEW 复习知识点卡片（题量不足时降级，UC-S-09 E3）',
  `question_cnt` INT             NOT NULL DEFAULT 5      COMMENT '推荐练习题量',
  `done_cnt`     INT             NOT NULL DEFAULT 0      COMMENT '已完成题量',
  `plan_date`    DATE            NOT NULL                COMMENT '计划日期',
  `is_deferred`  TINYINT         NOT NULL DEFAULT 0      COMMENT '是否顺延任务：1 由上周顺延而来 / 0 正常排期',
  `status`       TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0 未开始 / 1 进行中 / 2 已完成',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_plan` (`plan_id`, `plan_date`),
  KEY `idx_task_kp` (`kp_id`),
  CONSTRAINT `fk_task_plan` FOREIGN KEY (`plan_id`) REFERENCES `study_plan` (`id`),
  CONSTRAINT `fk_task_kp`   FOREIGN KEY (`kp_id`)   REFERENCES `knowledge_point` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='方案任务表';

-- 打卡记录：一次任务打卡一行（UC-S-10 执行学习计划与打卡；家长提醒与周报完成率的依据）
CREATE TABLE `plan_checkin` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '打卡ID',
  `task_id`     BIGINT UNSIGNED NOT NULL                COMMENT '方案任务ID',
  `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `checkin_date` DATE           NOT NULL                COMMENT '打卡日期',
  `done_cnt`    INT             NOT NULL DEFAULT 0      COMMENT '本次完成题量',
  `cost_min`    INT                 NULL                COMMENT '本次用时（分钟）',
  `remark`      VARCHAR(255)        NULL                COMMENT '学生备注/心得',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '打卡时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_checkin_task_date` (`task_id`, `checkin_date`),
  KEY `idx_checkin_student` (`student_id`, `checkin_date`),
  CONSTRAINT `fk_checkin_task`    FOREIGN KEY (`task_id`)    REFERENCES `plan_task` (`id`),
  CONSTRAINT `fk_checkin_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='学习打卡记录表（UC-S-10）';

-- =============================================================================
-- 四、做题、试卷与作业
-- =============================================================================

-- 试卷 / 作业：练习、课后作业、考试
CREATE TABLE `paper` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '试卷ID',
  `type`           VARCHAR(16)     NOT NULL                COMMENT '类型：PRACTICE 自主练习 / HOMEWORK 布置作业 / EXAM 考试',
  `title`          VARCHAR(64)     NOT NULL                COMMENT '试卷标题',
  `creator_id`     BIGINT UNSIGNED     NULL                COMMENT '创建者用户ID，自主练习可为空',
  `clazz_id`       BIGINT UNSIGNED     NULL                COMMENT '布置到的班级ID，type=HOMEWORK 时必填',
  `layer`          VARCHAR(16)         NULL                COMMENT '分层：BASIC 基础 / PLUS 提升 / CHALLENGE 挑战 / NULL 不分层',
  `total_score`    INT             NOT NULL DEFAULT 100    COMMENT '总分',
  `deadline`       DATETIME            NULL                COMMENT '截止时间',
  `status`         TINYINT         NOT NULL DEFAULT 0      COMMENT '状态：0 草稿 / 1 已发布 / 2 已撤回',
  `publish_at`     DATETIME            NULL                COMMENT '发布时间',
  `withdraw_at`    DATETIME            NULL                COMMENT '撤回时间（撤回后已提交的作答保留，UC-T-07 E5）',
  `submit_count`   INT             NOT NULL DEFAULT 0      COMMENT '已提交人数缓存（教师查看提交进度，UC-T-08）',
  `student_total`  INT             NOT NULL DEFAULT 0      COMMENT '发布时覆盖的学生数（提交进度分母）',
  `create_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_paper_clazz` (`clazz_id`, `status`),
  KEY `idx_paper_creator` (`creator_id`),
  CONSTRAINT `fk_paper_creator` FOREIGN KEY (`creator_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_paper_clazz`   FOREIGN KEY (`clazz_id`)   REFERENCES `clazz` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试卷/作业表';

-- 作业分层学生名单：记录"这份作业的某一层发给了哪些学生"（UC-T-07 分层布置 / 撤回时定位学生）
CREATE TABLE `paper_student` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `paper_id`    BIGINT UNSIGNED NOT NULL                COMMENT '试卷ID',
  `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `layer`       VARCHAR(16)         NULL                COMMENT '该生被分配到的层：BASIC / PLUS / CHALLENGE',
  `assign_type` VARCHAR(16)     NOT NULL DEFAULT 'MANUAL' COMMENT '分层方式：MANUAL 教师手动勾选 / AUTO 按学情自动分层',
  `submit_status` TINYINT       NOT NULL DEFAULT 0      COMMENT '提交状态：0 未提交 / 1 已提交 / 2 已批阅',
  `submit_at`   DATETIME            NULL                COMMENT '提交时间',
  `score`       INT                 NULL                COMMENT '本次作业得分',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_paper_student` (`paper_id`, `student_id`),
  KEY `idx_ps_student` (`student_id`, `submit_status`),
  CONSTRAINT `fk_ps_paper`   FOREIGN KEY (`paper_id`)   REFERENCES `paper` (`id`),
  CONSTRAINT `fk_ps_student` FOREIGN KEY (`student_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作业分层学生名单表（UC-T-07）';

-- 试卷-题目关联（多对多拆表，记录顺序与分值）
CREATE TABLE `paper_question` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `paper_id`    BIGINT UNSIGNED NOT NULL                COMMENT '试卷ID',
  `question_id` BIGINT UNSIGNED NOT NULL                COMMENT '题目ID',
  `seq`         INT             NOT NULL DEFAULT 1      COMMENT '题目序号',
  `score`       INT             NOT NULL DEFAULT 5      COMMENT '本题分值',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_paper_question` (`paper_id`, `question_id`),
  KEY `idx_pq_question` (`question_id`),
  CONSTRAINT `fk_pq_paper`    FOREIGN KEY (`paper_id`)    REFERENCES `paper` (`id`),
  CONSTRAINT `fk_pq_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='试卷-题目关联表';

-- 作答记录：一次作答一行，答错会自动进入错题本
CREATE TABLE `answer_record` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '作答ID',
  `student_id`   BIGINT UNSIGNED NOT NULL                COMMENT '学生用户ID',
  `paper_id`     BIGINT UNSIGNED     NULL                COMMENT '试卷ID，自主刷题可为空',
  `question_id`  BIGINT UNSIGNED NOT NULL                COMMENT '题目ID',
  `answer`       VARCHAR(512)        NULL                COMMENT '学生作答内容',
  `is_uncertain` TINYINT         NOT NULL DEFAULT 0      COMMENT '学生是否标记"不确定"：1 是 / 0 否（UC-S-02 第 3 步）',
  `is_correct`   TINYINT             NULL                COMMENT '是否正确：1 正确 / 0 错误 / NULL 待批阅（主观题）',
  `score`        INT                 NULL                COMMENT '得分（多选漏选得半分等规则由应用层实现）',
  `grade_status` TINYINT         NOT NULL DEFAULT 0      COMMENT '批阅状态：0 自动判分完成 / 1 待教师批阅 / 2 已批阅（UC-T-08）',
  `graded_at`    DATETIME            NULL                COMMENT '批阅时间',
  `grader_id`    BIGINT UNSIGNED     NULL                COMMENT '批阅教师用户ID',
  `cost_ms`      INT                 NULL                COMMENT '作答耗时（毫秒），上限 10 分钟',
  `batch_no`     VARCHAR(40)         NULL                COMMENT '提交批次号（用于提交幂等与断网续传，UC-S-02 E3/E4）',
  `submit_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提交时间',
  PRIMARY KEY (`id`),
  KEY `idx_ar_student` (`student_id`, `submit_at`),
  KEY `idx_ar_question` (`question_id`),
  KEY `idx_ar_paper` (`paper_id`),
  UNIQUE KEY `uk_ar_batch_q` (`batch_no`, `question_id`),
  KEY `idx_ar_grade` (`grade_status`),
  CONSTRAINT `fk_ar_student`  FOREIGN KEY (`student_id`)  REFERENCES `user` (`id`),
  CONSTRAINT `fk_ar_paper`    FOREIGN KEY (`paper_id`)    REFERENCES `paper` (`id`),
  CONSTRAINT `fk_ar_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`),
  CONSTRAINT `fk_ar_grader`   FOREIGN KEY (`grader_id`)   REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='作答记录表';

-- =============================================================================
-- 五、AI 答疑、通讯与通知
-- =============================================================================

-- AI 答疑记录：家长只读（决策 D2）
CREATE TABLE `qa_record` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '答疑ID',
  `student_id`   BIGINT UNSIGNED NOT NULL                COMMENT '提问学生用户ID',
  `question_id`  BIGINT UNSIGNED     NULL                COMMENT '关联题目ID，按知识点提问时可为空',
  `kp_id`        BIGINT UNSIGNED     NULL                COMMENT '关联知识点ID（家长按知识点筛选答疑记录，UC-P-07）',
  `ask_text`     VARCHAR(500)    NOT NULL                COMMENT '提问内容（不超过 500 字）',
  `ai_answer`    TEXT                NULL                COMMENT 'AI 分步讲解（标注"AI 生成，仅供参考"）',
  `audit_status` TINYINT         NOT NULL DEFAULT 1      COMMENT '内容审核状态：1 正常 / 0 命中敏感词已拦截（UC-S-13 E3）',
  `answered_at`  DATETIME            NULL                COMMENT 'AI 回答完成时间（超时未回答为空，UC-S-13 E2）',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '提问时间',
  PRIMARY KEY (`id`),
  KEY `idx_qa_student` (`student_id`, `create_time`),
  KEY `idx_qa_kp` (`kp_id`),
  -- 外键名在整个库内必须唯一：fk_qa_* 已被 question_audit 占用，这里用 fk_qr_*
  CONSTRAINT `fk_qr_student`  FOREIGN KEY (`student_id`)  REFERENCES `user` (`id`),
  CONSTRAINT `fk_qr_question` FOREIGN KEY (`question_id`) REFERENCES `question` (`id`),
  CONSTRAINT `fk_qr_kp`       FOREIGN KEY (`kp_id`)       REFERENCES `knowledge_point` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 答疑记录表（家长只读）';

-- 会话：私聊 / 群聊 / 社区
CREATE TABLE `session` (
  `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '会话ID',
  `type`          VARCHAR(16)     NOT NULL                COMMENT '类型：PRIVATE 私聊 / GROUP 群聊 / COMMUNITY 社区',
  `title`         VARCHAR(64)         NULL                COMMENT '会话名称（群聊/社区使用）',
  `owner_id`      BIGINT UNSIGNED     NULL                COMMENT '会话创建者用户ID',
  `clazz_id`      BIGINT UNSIGNED     NULL                COMMENT '所属班级ID：仅 COMMUNITY 社区会话有值，一个班一个社区（UC-C-06）',
  `last_msg_at`   DATETIME            NULL                COMMENT '最近一条消息时间（用于列表排序）',
  `create_time`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_session_clazz` (`clazz_id`),
  KEY `idx_session_type` (`type`, `last_msg_at`),
  CONSTRAINT `fk_session_owner` FOREIGN KEY (`owner_id`) REFERENCES `user` (`id`),
  CONSTRAINT `fk_session_clazz` FOREIGN KEY (`clazz_id`) REFERENCES `clazz` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会话表（私聊 / 群聊 / 社区）';

-- 会话成员（多对多）
CREATE TABLE `session_member` (
  `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `session_id` BIGINT UNSIGNED NOT NULL                COMMENT '会话ID',
  `user_id`    BIGINT UNSIGNED NOT NULL                COMMENT '成员用户ID',
  `join_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '加入时间',
  `last_read_message_id` BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '群消息个人已读位置',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_session_member` (`session_id`, `user_id`),
  KEY `idx_sm_user` (`user_id`),
  CONSTRAINT `fk_sm_session` FOREIGN KEY (`session_id`) REFERENCES `session` (`id`),
  CONSTRAINT `fk_sm_user`    FOREIGN KEY (`user_id`)    REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='会话成员表';

-- 消息
CREATE TABLE `message` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '消息ID',
  `session_id`   BIGINT UNSIGNED NOT NULL                COMMENT '所属会话ID',
  `sender_id`    BIGINT UNSIGNED NOT NULL                COMMENT '发送者用户ID',
  `content`      VARCHAR(500)    NOT NULL                COMMENT '消息内容（不超过 500 字）',
  `content_type` VARCHAR(16)     NOT NULL DEFAULT 'TEXT' COMMENT '内容类型：TEXT 文本 / CARD 学情卡片（教师引用该生错题与学情片段，UC-T-12）',
  `ref_student_id` BIGINT UNSIGNED   NULL                COMMENT '引用的学生ID（学情卡片消息指向哪个孩子）',
  `audit_status` TINYINT         NOT NULL DEFAULT 1      COMMENT '内容审核状态：1 正常 / 0 命中敏感词待处理（管理员内容审核，P2）',
  `read_flag`    TINYINT         NOT NULL DEFAULT 0      COMMENT '是否已读：1 已读 / 0 未读',
  `send_time`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '发送时间',
  PRIMARY KEY (`id`),
  KEY `idx_msg_session` (`session_id`, `send_time`),
  KEY `idx_msg_sender` (`sender_id`),
  CONSTRAINT `fk_msg_session` FOREIGN KEY (`session_id`) REFERENCES `session` (`id`),
  CONSTRAINT `fk_msg_sender`  FOREIGN KEY (`sender_id`)  REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='消息表';

-- 通知：系统通知 / 作业通知 / 学情周报 / 学习提醒
CREATE TABLE `notification` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '通知ID',
  `receiver_id`  BIGINT UNSIGNED NOT NULL                COMMENT '接收者用户ID',
  `type`         VARCHAR(24)     NOT NULL                COMMENT '类型：SYSTEM 系统 / HOMEWORK 作业 / WEEKLY 学情周报 / BIND 绑定申请 / FEEDBACK 教师反馈 / REMIND 学习提醒',
  `sub_type`     VARCHAR(24)         NULL                COMMENT '子类型，如 REMIND 下的 PLAN 学习计划提醒 / WRONG 错题复习提醒',
  `title`        VARCHAR(64)     NOT NULL                COMMENT '标题',
  `content`      VARCHAR(512)        NULL                COMMENT '正文',
  `biz_id`       BIGINT UNSIGNED     NULL                COMMENT '关联业务ID（如作业ID、试卷ID、绑定申请ID、方案任务ID）',
  `remind_at`    DATETIME            NULL                COMMENT '计划提醒时间（家长为 UC-P-06 设置的学习提醒；到点由定时任务推送）',
  `read_flag`    TINYINT         NOT NULL DEFAULT 0      COMMENT '是否已读：1 已读 / 0 未读',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_notify_receiver` (`receiver_id`, `read_flag`, `create_time`),
  KEY `idx_notify_remind` (`remind_at`),
  CONSTRAINT `fk_notify_receiver` FOREIGN KEY (`receiver_id`) REFERENCES `user` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='通知表';

-- 短信验证码：注册 / 登录 / 找回密码（开发阶段可查表代替真实短信）
CREATE TABLE `sms_code` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone`       VARCHAR(11)     NOT NULL                COMMENT '手机号',
  `code`        VARCHAR(6)      NOT NULL                COMMENT '6 位验证码',
  `scene`       VARCHAR(16)     NOT NULL                COMMENT '使用场景：REGISTER 注册 / LOGIN 登录 / RESET 找回密码 / BIND 绑定',
  `fail_count`  INT             NOT NULL DEFAULT 0      COMMENT '校验失败次数（达 5 次作废）',
  `expire_at`   DATETIME        NOT NULL                COMMENT '过期时间（生成后 5 分钟）',
  `used`        TINYINT         NOT NULL DEFAULT 0      COMMENT '是否已使用：1 已用 / 0 未用',
  `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_sms_phone` (`phone`, `scene`, `create_time`),
  KEY `idx_sms_expire` (`expire_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='短信验证码表';

SET FOREIGN_KEY_CHECKS = 1;

-- =============================================================================
-- 表清单（共 30 张，供 ER 图核对；★ = 实验五~六冲刺必用）
--   账号权限：user ★, student_profile ★, family_binding ★, user_visibility,
--            teacher_subject, clazz ★, class_join_request, class_member ★
--   题库：    subject ★, knowledge_point ★, question ★, question_kp ★,
--            question_audit, file_record
--   错题学情：wrong_question ★, wrong_category ★, report, study_plan ★,
--            plan_task ★, plan_checkin
--   做题作业：paper ★, paper_question ★, paper_student ★, answer_record ★
--   AI 与通讯：qa_record, session, session_member, message, notification
--   辅助：    sms_code（验证码，开发期用它代替真实短信）
--
-- 按用途分三批执行也可以：
--   批 1（冲刺最小集，12 张）：subject, knowledge_point, file_record,
--        user, student_profile, question, question_kp,
--        wrong_question, wrong_category, answer_record, paper, paper_question
--   批 2（班级与作业，8 张）：clazz, class_join_request, class_member,
--        family_binding, user_visibility, paper_student, teacher_subject, question_audit
--   批 3（方案与其它，10 张）：study_plan, plan_task, plan_checkin, report,
--        qa_record, session, session_member, message, notification, sms_code
--
-- 设计约定：
--   · 主键 BIGINT UNSIGNED AUTO_INCREMENT，时间字段 create_time / update_time
--   · 逻辑删除 deleted_at（NULL 未删除）；错题保留 30 天可恢复
--   · 状态字段用 TINYINT / 短 VARCHAR，取值写在字段注释里，不建枚举表
--   · 外键全部显式声明（CONSTRAINT ... FOREIGN KEY），便于 ER 工具识别关系
--   · 冗余/缓存字段（wrong_count、member_count、submit_count、cnt）由应用层维护，
--     写操作后必须同步重算，避免与明细数据漂移
-- =============================================================================
