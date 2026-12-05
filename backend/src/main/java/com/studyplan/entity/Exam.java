package com.studyplan.entity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

/** 一场考试（老师手工录入的成绩批次） */
@Data
@TableName("exam")
public class Exam {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long clazzId;
    private Long subjectId;
    private String name;
    private LocalDate examDate;
    private Integer fullScore;
    private Long createdBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime deletedAt;

    /** 折算成百分制，便于不同满分的考试互相比较 */
    public BigDecimal percent(BigDecimal score) {
        if (score == null || fullScore == null || fullScore <= 0) {
            return BigDecimal.ZERO;
        }
        return score.multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(fullScore), 1, java.math.RoundingMode.HALF_UP);
    }
}
