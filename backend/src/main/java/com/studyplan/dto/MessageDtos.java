package com.studyplan.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** 家校沟通（UC-T-12 / UC-P-08 / UC-P-03） */
public final class MessageDtos {

    private MessageDtos() {
    }

    public static final int MAX_LENGTH = 500;

    /** 会话列表的一行。PRIVATE 的 title 为对方称呼；unread 为对方发来、我还没读的条数（群聊不计未读） */
    public record ConversationView(Long id, String type, String title, Long peerId, String peerRole, String lastMessage,
                                   LocalDateTime lastMsgAt, long unread, boolean canSend) {
    }

    /** 学情卡片：教师引用的学生学情片段，按查看时的数据生成；查看的家长已解绑时为空 */
    public record StudentCard(Long studentId, String studentName, int wrongLast7Days, List<CardPoint> weakPoints) {
    }

    public record CardPoint(String kpName, int errorCount, BigDecimal mastery) {
    }

    /**
     * contentType：TEXT 文本 / CARD 学情卡片 / ACK 确认收到（UC-P-10）。
     * confirmed：私聊里老师发的这条，对方之后已点过"确认收到"（只对老师的消息有意义）。
     */
    public record MessageView(Long id, Long senderId, String senderName, boolean mine, String content, String contentType,
                              StudentCard card, boolean read, LocalDateTime sendTime, boolean confirmed) {
    }

    /** 消息按时间正序；hasMore 表示还有更早的，用最早一条的 id 作为 before 继续翻 */
    public record MessagePage(ConversationView conversation, List<MessageView> messages, boolean hasMore) {
    }

    public record SendRequest(
            @NotBlank(message = "消息不能为空") @Size(max = MAX_LENGTH, message = "消息不能超过 500 字") String content) {
    }

    /** 教师给某个学生的家长发学习反馈；withCard=true 时附上该生的学情卡片 */
    public record FeedbackRequest(
            @NotNull(message = "请选择学生") Long studentId,
            @NotNull(message = "请选择家长") Long parentId,
            @NotBlank(message = "消息不能为空") @Size(max = MAX_LENGTH, message = "消息不能超过 500 字") String content,
            boolean withCard) {
    }

    /** 家长给任课老师发消息 */
    public record ParentMessageRequest(
            @NotNull(message = "请选择老师") Long teacherId,
            @NotBlank(message = "消息不能为空") @Size(max = MAX_LENGTH, message = "消息不能超过 500 字") String content) {
    }

    /** 班级通知：发给本班学生已绑定的家长（进消息中心） */
    public record ClassNoticeRequest(
            @NotBlank(message = "请填写通知标题") @Size(max = 40, message = "标题不能超过 40 字") String title,
            @NotBlank(message = "请填写通知内容") @Size(max = MAX_LENGTH, message = "通知不能超过 500 字") String content) {
    }

    public record NoticeResult(int parentCount, int studentCount) {
    }

    /** 教师端选人：本班每个学生与其已绑定的家长；parents 为空即 E1"该生暂无绑定家长" */
    public record StudentParents(Long studentId, String studentName, List<ParentRef> parents) {
    }

    public record ParentRef(Long parentId, String nickname, String relation) {
    }

    /** 家长端选人：孩子的任课老师（孩子所在班级的班主任） */
    public record TeacherRef(Long teacherId, String nickname, Long studentId, String studentName, String className) {
    }

    // ------------------------------------------------------------------ UC-T-11 通讯 / UC-P-10 消息反馈

    /** 教师给本班学生发私信 */
    public record ToStudentRequest(
            @NotNull(message = "请选择学生") Long studentId,
            @NotBlank(message = "消息不能为空") @Size(max = MAX_LENGTH, message = "消息不能超过 500 字") String content) {
    }

    /** 学生给本班老师发私信 */
    public record ToTeacherRequest(
            @NotNull(message = "请选择老师") Long teacherId,
            @NotBlank(message = "消息不能为空") @Size(max = MAX_LENGTH, message = "消息不能超过 500 字") String content) {
    }

    /** 学生端选人：我所在班级的老师 */
    public record MyTeacher(Long teacherId, String nickname, Long clazzId, String className) {
    }

    /** 建群：clazzId 必填；studentIds 为空表示全班（已通过的成员），否则只拉这些本班学生 */
    public record GroupCreateRequest(
            @NotNull(message = "请选择班级") Long clazzId,
            @Size(max = 30, message = "群名称不能超过 30 字") String title,
            List<Long> studentIds) {
    }

    public record GroupMembersRequest(
            @NotEmpty(message = "请选择学生") @Size(max = 200, message = "一次最多 200 人") List<Long> studentIds) {
    }

    public record GroupMember(Long userId, String name, String role, boolean owner) {
    }

    /** 确认收到：created=false 表示之前已确认过（幂等），ack 为那条确认消息 */
    public record AckResult(MessageView ack, boolean created) {
    }
}
