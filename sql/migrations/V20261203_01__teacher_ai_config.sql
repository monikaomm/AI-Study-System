-- 老师自带 AI Key：每个老师可以填自己的（DeepSeek / 通义 / 任意 OpenAI 兼容）密钥，
-- 拍照导入试卷时用他自己的额度；没填就走全局配置。
CREATE TABLE IF NOT EXISTS `ai_config` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '归属老师',
    `provider`    VARCHAR(32)     NOT NULL                COMMENT 'deepseek / dashscope / custom',
    `endpoint`    VARCHAR(255)        NULL                COMMENT '接口地址；空则按 provider 取默认值',
    `api_key_enc` VARCHAR(512)        NULL                COMMENT 'AES-GCM 加密后的密钥，禁止明文',
    `model`       VARCHAR(64)         NULL                COMMENT '文本模型',
    `vision_model` VARCHAR(64)        NULL                COMMENT '视觉模型',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ai_config_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='老师自带的 AI 接口配置（密钥加密存储）';
