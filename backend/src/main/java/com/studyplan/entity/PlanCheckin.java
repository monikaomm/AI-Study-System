package com.studyplan.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("plan_checkin")
public class PlanCheckin {
    /** 打卡ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 方案任务ID */
    private Long taskId;
    /** 学生用户ID */
    private Long studentId;
    /** 打卡日期 */
    private LocalDate checkinDate;
    /** 本次完成题量 */
    private Integer doneCnt;
    /** 本次用时（分钟） */
    private Integer costMin;
    /** 学生备注/心得 */
    private String remark;
    /** 打卡时间 */
    private LocalDateTime createTime;
}
