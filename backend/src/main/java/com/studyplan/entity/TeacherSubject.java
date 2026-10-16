package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("teacher_subject")
public class TeacherSubject {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 教师用户ID */
    private Long teacherId;
    /** 任教学科ID */
    private Long subjectId;
    /** 任教学校（学校不在列表时可手填） */
    private String school;
    /** 教师资格证明审核状态：0 未提交 / 1 待审核 / 2 通过 / 3 拒绝（P2） */
    private Integer certStatus;
    /** 创建时间 */
    private LocalDateTime createTime;
}
