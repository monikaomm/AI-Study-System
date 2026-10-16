package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("paper")
public class Paper {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** PRACTICE / HOMEWORK / EXAM */
    private String type;
    private String title;
    private Long creatorId;
    private Long clazzId;
    private String layer;
    private Integer totalScore;
    private LocalDateTime deadline;
    private Integer status;
    private LocalDateTime publishAt;
    private LocalDateTime withdrawAt;
    private Integer submitCount;
    private Integer studentTotal;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
