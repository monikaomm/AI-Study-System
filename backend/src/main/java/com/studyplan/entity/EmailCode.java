package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 邮箱验证码，规则与 sms_code 一致（6 位、5 分钟、60 秒冷却、错 5 次作废） */
@Data
@TableName("email_code")
public class EmailCode {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String email;
    private String code;
    private String scene;
    private Integer failCount;
    private LocalDateTime expireAt;
    private Integer used;
    private LocalDateTime createTime;
}
