package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("paper_student")
public class PaperStudent {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 试卷ID */
    private Long paperId;
    /** 学生用户ID */
    private Long studentId;
    /** 该生被分配到的层：BASIC / PLUS / CHALLENGE */
    private String layer;
    /** 分层方式：MANUAL 教师手动勾选 / AUTO 按学情自动分层 */
    private String assignType;
    /** 提交状态：0 未提交 / 1 已提交 / 2 已批阅 */
    private Integer submitStatus;
    /** 提交时间 */
    private LocalDateTime submitAt;
    /** 本次作业得分 */
    private Integer score;
    /** 创建时间 */
    private LocalDateTime createTime;
}
