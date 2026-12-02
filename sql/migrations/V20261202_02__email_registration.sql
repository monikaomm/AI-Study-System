-- 邮箱注册：user.email 唯一可空；手机号改为可空（邮箱账号没有手机号）；邮箱验证码表
-- 注意：部署脚本每次都会重跑所有迁移，这里必须是幂等的（列/索引存在就跳过）

SET @db := DATABASE();

-- 1) user.email：不存在才加
SET @has_email := (SELECT COUNT(*) FROM information_schema.COLUMNS
                   WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'user' AND COLUMN_NAME = 'email');
SET @ddl := IF(@has_email = 0,
    'ALTER TABLE `user` ADD COLUMN `email` VARCHAR(128) NULL COMMENT ''邮箱（登录账号之一，全局唯一；注销时改写为墓碑值）'' AFTER `phone`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) phone 允许为空（邮箱账号没有手机号）；重复执行结果一致
ALTER TABLE `user`
    MODIFY COLUMN `phone` VARCHAR(20) NULL COMMENT '手机号（登录账号之一，全局唯一；注销时改写为墓碑值 D+用户ID）';

-- 3) 邮箱唯一键：不存在才加
SET @has_uk := (SELECT COUNT(*) FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = @db AND TABLE_NAME = 'user' AND INDEX_NAME = 'uk_user_email');
SET @ddl2 := IF(@has_uk = 0,
    'ALTER TABLE `user` ADD UNIQUE KEY `uk_user_email` (`email`)',
    'DO 0');
PREPARE stmt2 FROM @ddl2;
EXECUTE stmt2;
DEALLOCATE PREPARE stmt2;

-- 4) 邮箱验证码表
CREATE TABLE IF NOT EXISTS `email_code` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `email`       VARCHAR(128)    NOT NULL                COMMENT '接收邮箱',
    `code`        CHAR(6)         NOT NULL                COMMENT '6 位数字验证码（明文，仅短期有效）',
    `scene`       VARCHAR(16)     NOT NULL                COMMENT '用途：REGISTER 注册 / LOGIN 登录 / RESET 找回密码',
    `fail_count`  INT             NOT NULL DEFAULT 0      COMMENT '已试错次数，达上限作废',
    `expire_at`   DATETIME        NOT NULL                COMMENT '过期时间',
    `used`        TINYINT         NOT NULL DEFAULT 0      COMMENT '是否已使用：1 已用 / 0 未用',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (`id`),
    KEY `idx_email_code_target` (`email`, `scene`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='邮箱验证码（规则与 sms_code 一致）';
