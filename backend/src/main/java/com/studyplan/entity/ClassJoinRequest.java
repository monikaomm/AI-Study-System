package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("class_join_request")
public class ClassJoinRequest {
    /** 申请ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 目标班级ID */
    private Long clazzId;
    /** 申请学生用户ID */
    private Long studentId;
    /** 状态：PENDING 待确认 / APPROVED 已通过 / REJECTED 已拒绝 */
    private String status;
    /** 拒绝原因（选填） */
    private String reason;
    /** 申请时间 */
    private LocalDateTime applyAt;
    /** 教师处理时间 */
    private LocalDateTime handleAt;
    /** 处理人（教师）用户ID */
    private Long handlerId;
}
