package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("message")
public class Message {
    /** 消息ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属会话ID */
    private Long sessionId;
    /** 发送者用户ID */
    private Long senderId;
    /** 消息内容（不超过 500 字） */
    private String content;
    /** 内容类型：TEXT 文本 / CARD 学情卡片（教师引用该生错题与学情片段，UC-T-12） */
    private String contentType;
    /** 引用的学生ID（学情卡片消息指向哪个孩子） */
    private Long refStudentId;
    /** 内容审核状态：1 正常 / 0 命中敏感词待处理（管理员内容审核，P2） */
    private Integer auditStatus;
    /** 是否已读：1 已读 / 0 未读 */
    private Integer readFlag;
    /** 发送时间 */
    private LocalDateTime sendTime;
}
