package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("answer_record")
public class AnswerRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long paperId;
    private Long questionId;
    private String answer;
    private Integer isUncertain;
    /** 1 正确 / 0 错误 / NULL 待批阅 */
    private Integer isCorrect;
    private Integer score;
    /** 0 自动判分完成 / 1 待教师批阅 / 2 已批阅 */
    private Integer gradeStatus;
    private LocalDateTime gradedAt;
    private Long graderId;
    private Integer costMs;
    private String batchNo;
    private LocalDateTime submitAt;
}
