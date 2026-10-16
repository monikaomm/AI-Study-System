package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("question_audit")
public class QuestionAudit {
    /** 审核记录ID */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 被审核题目ID */
    private Long questionId;
    /** 提交人（教师）用户ID */
    private Long submitterId;
    /** 审核人（管理员）用户ID，待审核时为空 */
    private Long auditorId;
    /** 审核状态：PENDING 待审核 / APPROVED 通过 / REJECTED 拒绝 */
    private String status;
    /** 审核意见 */
    private String opinion;
    /** 提交时间 */
    private LocalDateTime submitAt;
    /** 审核时间 */
    private LocalDateTime auditAt;
}
