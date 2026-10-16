package com.studyplan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("question_kp")
public class QuestionKp {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 题目ID */
    private Long questionId;
    /** 知识点ID */
    private Long kpId;
    /** 是否主知识点：1 是（一道题一个主知识点）/ 0 否 */
    private Integer isPrimary;
}
