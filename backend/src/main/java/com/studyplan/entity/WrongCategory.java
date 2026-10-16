package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("wrong_category")
public class WrongCategory {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long subjectId;
    private String type;
    private String chapter;
    private Integer cnt;
    private LocalDateTime updateTime;
}
