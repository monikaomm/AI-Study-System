package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("qa_record")
public class QaRecord {
    /** 答疑ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 提问学生用户ID */
    private Long studentId;
    /** 关联题目ID，按知识点提问时可为空 */
    private Long questionId;
    /** 关联知识点ID（家长按知识点筛选答疑记录，UC-P-07） */
    private Long kpId;
    /** 提问内容（不超过 500 字） */
    private String askText;
    /** AI 分步讲解（标注"AI 生成，仅供参考"） */
    private String aiAnswer;
    /** 内容审核状态：1 正常 / 0 命中敏感词已拦截（UC-S-13 E3） */
    private Integer auditStatus;
    /** AI 回答完成时间（超时未回答为空，UC-S-13 E2） */
    private LocalDateTime answeredAt;
    /** 提问时间 */
    private LocalDateTime createTime;
}
