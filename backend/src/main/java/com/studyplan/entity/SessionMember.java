package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("session_member")
public class SessionMember {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 会话ID */
    private Long sessionId;
    /** 成员用户ID */
    private Long userId;
    /** 加入时间 */
    private LocalDateTime joinTime;
    /** 该成员已经看到的最晚群消息 ID；私聊沿用消息行上的已读状态。 */
    private Long lastReadMessageId;
}
