package com.studyplan.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("wrong_question")
public class WrongQuestion {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long questionId;
    private Long subjectId;
    private Long kpId;
    private String questionType;
    private String chapter;
    /** PHOTO / EXAM / MANUAL */
    private String source;
    private String imageUrl;
    private Long fileId;
    private String stemSnapshot;
    private String myAnswer;
    private String correctAnswer;
    /** 0 待确认 / 1 已确认；错题本只展示 1 */
    private Integer recognizeStatus;
    private Integer retryCount;
    private String wrongReason;
    private BigDecimal mastery;
    /** 0 未掌握 / 1 复习中 / 2 已掌握 */
    private Integer masteryStatus;
    private Integer repeatCount;
    private Long mergedFromId;
    private LocalDateTime firstAt;
    private LocalDateTime lastReviewAt;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime deletedAt;
}
