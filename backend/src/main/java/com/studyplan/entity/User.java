package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 用户表（学生 / 教师 / 家长 / 管理员共用）。表名 user 在部分语境下是关键字，故加反引号。 */
@Data
@TableName("`user`")
public class User {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String phone;
    private String email;
    private String passwordHash;
    private String role;
    private String nickname;
    private String avatar;
    private Integer status;
    private Integer failCount;
    private LocalDateTime lockedUntil;
    private Integer tokenVersion;
    private LocalDateTime pwdUpdateAt;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime deletedAt;
}
