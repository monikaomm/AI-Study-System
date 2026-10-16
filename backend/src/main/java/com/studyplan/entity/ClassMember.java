package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("class_member")
public class ClassMember {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 班级ID */
    private Long clazzId;
    /** 学生用户ID */
    private Long studentId;
    /** 加入状态：1 已通过 / 0 待教师确认 */
    private Integer joinStatus;
    /** 该生在本班的错题数缓存（教师成员名单展示，UC-T-02） */
    private Integer wrongCount;
    /** 最近活跃时间（教师成员名单展示"最近活跃"） */
    private LocalDateTime activeAt;
    /** 加入时间 */
    private LocalDateTime joinedAt;
}
