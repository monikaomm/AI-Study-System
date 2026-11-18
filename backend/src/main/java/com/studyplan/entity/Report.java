package com.studyplan.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("report")
public class Report {
    /** 报告ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 归属ID：个人报告为学生ID，班级报告为班级ID */
    private Long ownerId;
    /** 报告类型：PERSONAL 个人 / CLASS 班级 */
    private String type;
    /** 统计周期：WEEK 本周 / MONTH 本月 / ALL 全部 */
    private String period;
    private LocalDateTime periodStart;
    private LocalDateTime periodEnd;
    private String scheduledKey;
    private Integer errorTotal;
    /** 错题总数 */
    private Integer wrongTotal;
    /** 周期内作答总题数 */
    private Integer totalCnt;
    /** 正确率（百分比，0.00~100.00） */
    private BigDecimal correctRate;
    /** 薄弱知识点快照：[{kpId,kpName,cnt,mastery}] */
    private String weakSnapshot;
    /** 系统给出的提升建议（可追溯到具体知识点） */
    private String suggestion;
    /** 教师评语（家校沟通/周报展示，UC-T-12、UC-P-04） */
    private String teacherComment;
    private Long teacherCommentAuthorId;
    /** 方案完成率（百分比，家长周报展示） */
    private BigDecimal planRate;
    /** 生成时间 */
    private LocalDateTime generatedAt;
}
