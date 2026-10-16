package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("notification")
public class Notification {
    /** 通知ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 接收者用户ID */
    private Long receiverId;
    /** 类型：SYSTEM 系统 / HOMEWORK 作业 / WEEKLY 学情周报 / BIND 绑定申请 / FEEDBACK 教师反馈 / REMIND 学习提醒 */
    private String type;
    /** 子类型，如 REMIND 下的 PLAN 学习计划提醒 / WRONG 错题复习提醒 */
    private String subType;
    /** 标题 */
    private String title;
    /** 正文 */
    private String content;
    /** 关联业务ID（如作业ID、试卷ID、绑定申请ID、方案任务ID） */
    private Long bizId;
    /** 计划提醒时间（家长为 UC-P-06 设置的学习提醒；到点由定时任务推送） */
    private LocalDateTime remindAt;
    /** 是否已读：1 已读 / 0 未读 */
    private Integer readFlag;
    /** 创建时间 */
    private LocalDateTime createTime;
}
