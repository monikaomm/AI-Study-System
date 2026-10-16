package com.studyplan.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("student_profile")
public class StudentProfile {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String realName;
    private String studentNo;
    private String grade;
    private String school;
    private Integer gender;
    private LocalDate birthDate;
    private String parentHint;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
