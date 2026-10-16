package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("question")
public class Question {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long subjectId;
    private Long kpId;
    private String chapter;
    /** CHOICE / MULTI / FILL / SUBJECTIVE */
    private String type;
    private Integer difficulty;
    private String stem;
    private String imageUrl;
    /** 选项，JSON 数组字符串，如 ["A. 5","B. 6"] */
    private String options;
    private String answer;
    private String analysis;
    private String source;
    private Integer auditStatus;
    private Long creatorId;
    private Long clazzId;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private LocalDateTime deletedAt;
}
