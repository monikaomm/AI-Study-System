package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("family_binding")
public class FamilyBinding {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long parentId;
    private Long studentId;
    private String relation;
    private String relationRemark;
    /** PENDING / BOUND / REJECTED / UNBOUND / EXPIRED */
    private String status;
    private String visibilityScope;
    private LocalDateTime applyAt;
    private LocalDateTime expireAt;
    private LocalDateTime boundAt;
    private LocalDateTime unbindAt;
    private String rejectReason;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
