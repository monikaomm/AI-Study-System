package com.studyplan.dto;

import java.time.LocalDateTime;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 家长绑定 / 解绑学生账号（UC-P-02） */
public final class BindingDtos {

    private BindingDtos() {
    }

    /** account：学生手机号（11 位）或学号；relation 选填：父亲 / 母亲 / 祖辈 / 其他监护人等 */
    public record BindRequest(
            @NotBlank(message = "请输入孩子的手机号或学号") @Size(max = 32, message = "手机号或学号不正确") String account,
            @Size(max = 16, message = "关系不能超过 16 个字") String relation) {
    }

    /** 家长改"我是孩子的…"（UC-P-09 管理多个孩子）；空字符串表示清空 */
    public record RelationRequest(@Size(max = 16, message = "关系不能超过 16 个字") String relation) {
    }

    public record RejectBindRequest(@Size(max = 64, message = "拒绝原因不能超过 64 个字符") String reason) {
    }

    /**
     * 家长视角的一条绑定记录；status：PENDING 待孩子确认 / BOUND 已绑定 / REJECTED 已拒绝 / EXPIRED 超时失效 / UNBOUND 已解绑。
     * 未绑定时只给昵称与打码手机号，真实姓名与年级在孩子确认后才可见。
     */
    public record ParentBindingView(Long id, Long studentId, String nickname, String maskedPhone, String realName,
                                    String grade, String relation, String status, LocalDateTime applyAt,
                                    LocalDateTime expireAt, LocalDateTime boundAt, LocalDateTime unbindAt,
                                    String rejectReason) {
    }

    /** duplicate：已有待确认的申请或已绑定，本次没有新建申请、也没有再发通知（E5） */
    public record BindResult(ParentBindingView binding, boolean duplicate, String message) {
    }

    /** 学生视角：待确认的申请与已绑定的家长 */
    public record StudentBindingView(Long id, Long parentId, String parentNickname, String maskedPhone,
                                     String relation, String status, LocalDateTime applyAt, LocalDateTime expireAt,
                                     LocalDateTime boundAt) {
    }
}
