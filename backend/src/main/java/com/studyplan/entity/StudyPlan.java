package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("study_plan")
public class StudyPlan {
    /** 方案ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 学生用户ID */
    private Long studentId;
    /** 方案周期，如 2026-W37 */
    private String period;
    /** 方案目标描述 */
    private String goal;
    /** 每日计划时长（分钟），范围 10~120 */
    private Integer dailyMin;
    /** 方案来源：AI 系统生成 / MANUAL 学生手动调整（UC-S-09 第 5 步） */
    private String creatorType;
    /** 本次未排入、顺延到下周的弱项知识点ID（逗号分隔，UC-S-09 E2 弱项>7 个时） */
    private String deferredKps;
    /** 学生/家长提出的方案调整申请内容（UC-S-10、UC-P-06 向教师提建议） */
    private String adjustRequest;
    private String adjustReply;
    private Long adjustTeacherId;
    private LocalDateTime adjustRequestedAt;
    private LocalDateTime adjustRepliedAt;
    /** 状态：1 进行中 / 2 已完成 / 0 已放弃 */
    private Integer status;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
