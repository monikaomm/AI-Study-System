package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 老师自带的 AI 接口配置；api_key_enc 是加密后的密钥，不存明文 */
@Data
@TableName("ai_config")
public class AiConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String provider;
    private String endpoint;
    private String apiKeyEnc;
    private String model;
    private String visionModel;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
