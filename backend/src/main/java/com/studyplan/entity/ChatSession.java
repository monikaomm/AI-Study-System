package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("`session`")
public class ChatSession {
    /** 会话ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 类型：PRIVATE 私聊 / GROUP 群聊 / COMMUNITY 社区 */
    private String type;
    /** 会话名称（群聊/社区使用） */
    private String title;
    /** 会话创建者用户ID */
    private Long ownerId;
    /** 所属班级ID：仅 COMMUNITY 社区会话有值，一个班一个社区 */
    private Long clazzId;
    /** 最近一条消息时间（用于列表排序） */
    private LocalDateTime lastMsgAt;
    /** 创建时间 */
    private LocalDateTime createTime;
}
