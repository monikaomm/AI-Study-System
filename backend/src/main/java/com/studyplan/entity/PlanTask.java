package com.studyplan.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("plan_task")
public class PlanTask {
    /** 任务ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属方案ID */
    private Long planId;
    /** 针对的知识点ID */
    private Long kpId;
    /** 当日任务顺序号（每日推荐排序） */
    private Integer seqNo;
    /** 任务类型：PRACTICE 练习 / REVIEW 复习知识点卡片（题量不足时降级，UC-S-09 E3） */
    private String taskType;
    /** 推荐练习题量 */
    private Integer questionCnt;
    /** 已完成题量 */
    private Integer doneCnt;
    /** 计划日期 */
    private LocalDate planDate;
    /** 是否顺延任务：1 由上周顺延而来 / 0 正常排期 */
    private Integer isDeferred;
    /** 状态：0 未开始 / 1 进行中 / 2 已完成 */
    private Integer status;
    /** 创建时间 */
    private LocalDateTime createTime;
}
