package com.studyplan.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import com.fasterxml.jackson.databind.JsonNode;
import com.studyplan.support.ApiTestBase;

/**
 * UC-P-02 绑定 / 解绑学生账号。测试要点（docs/03）：绑定数 2/3/4 位家长、家长绑 4/5/6 个孩子、
 * 24 小时边界 23:59 / 24:00 / 24:01、拒绝后重申请、重复申请、解绑后访问数据、家长越权写接口。
 * seed.sql：家长 3（演示家长）已绑定学生 1（演示学生，学号 S2026001）。
 * 额外账号直接写库（复用演示账号的密码哈希，密码同为 Test1234），比走注册流程快。
 */
class FamilyBindingApiTest extends ApiTestBase {

    private static final String P = "/api/parent/bindings";
    private static final String S = "/api/student/bindings";

    private long insertUser(String phone, String role, String nickname) {
        jdbc.update("INSERT INTO `user` (phone, password_hash, role, nickname, status, token_version) "
                + "SELECT ?, password_hash, ?, ?, 1, 1 FROM `user` WHERE id = 1", phone, role, nickname);
        long id = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = ?", Long.class, phone);
        if ("STUDENT".equals(role)) {
            jdbc.update("INSERT INTO student_profile (user_id, real_name, student_no, grade) VALUES (?, ?, ?, '七年级')",
                    id, nickname + "真名", "NO" + phone.substring(7));
        }
        return id;
    }

    private void insertBound(long parentId, long studentId) {
        jdbc.update("INSERT INTO family_binding (parent_id, student_id, status, bound_at) VALUES (?, ?, 'BOUND', NOW())",
                parentId, studentId);
    }

    private ResultActions apply(String parentToken, String account, String relation) throws Exception {
        return postJson(P, parentToken, relation == null ? Map.of("account", account) : Map.of("account", account, "relation", relation));
    }

    private long applyOk(String parentToken, String account) throws Exception {
        JsonNode r = body(apply(parentToken, account, null).andExpect(status().isOk()));
        return r.at("/data/binding/id").asLong();
    }

    private ResultActions confirm(String studentToken, long id) throws Exception {
        return postJson(S + "/" + id + "/confirm", studentToken, Map.of());
    }

    private ResultActions del(String url, String token) throws Exception {
        return mvc.perform(auth(delete(url), token));
    }

    private int notices(long receiverId, String subType) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = ? AND type = 'BIND' AND sub_type = ?",
                Integer.class, receiverId, subType);
    }

    private long seedBindingId() {
        return jdbc.queryForObject("SELECT id FROM family_binding WHERE parent_id = 3 AND student_id = 1", Long.class);
    }

    // ------------------------------------------------------------------ 主流程

    @Test
    void applyByPhoneThenStudentConfirmsAndParentCanRead() throws Exception {
        long kid = insertUser("13600000011", "STUDENT", "小明");
        String parent = parentToken();
        String child = login("13600000011", DEMO_PASSWORD);

        long id = body(apply(parent, "13600000011", "父亲").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.binding.status").value("PENDING"))
                .andExpect(jsonPath("$.data.binding.nickname").value("小明"))
                .andExpect(jsonPath("$.data.binding.maskedPhone").value("136****0011"))
                // 孩子确认前看不到真实姓名与年级
                .andExpect(jsonPath("$.data.binding.realName").doesNotExist())
                .andExpect(jsonPath("$.data.binding.grade").doesNotExist()))
                .at("/data/binding/id").asLong();
        assertThat(jdbc.queryForObject("SELECT TIMESTAMPDIFF(HOUR, apply_at, expire_at) FROM family_binding WHERE id = ?",
                Integer.class, id)).isEqualTo(24);
        assertThat(jdbc.queryForObject("SELECT relation_remark FROM family_binding WHERE id = ?", String.class, id))
                .isEqualTo("小明真名的父亲");

        // 孩子收到绑定申请通知，能看到家长昵称与关系
        assertThat(notices(kid, "BIND_REQUEST")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT title FROM notification WHERE receiver_id = ? AND type = 'BIND'", String.class, kid))
                .isEqualTo("演示家长（父亲） 申请绑定你的账号");
        getWith(S, child).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data[0].parentNickname").value("演示家长"))
                .andExpect(jsonPath("$.data[0].relation").value("父亲"));

        // 确认前家长看不到孩子的学情
        getWith("/api/parent/children/" + kid + "/wrong-questions", parent).andExpect(status().isForbidden());

        confirm(child, id).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("BOUND"));
        assertThat(notices(3, "BIND_APPROVED")).isEqualTo(1);
        getWith("/api/parent/children/" + kid + "/wrong-questions", parent).andExpect(status().isOk());
        getWith("/api/parent/children", parent).andExpect(jsonPath("$.data.length()").value(2));
        getWith(P, parent).andExpect(jsonPath("$.data[0].id").value(id))
                .andExpect(jsonPath("$.data[0].status").value("BOUND"))
                .andExpect(jsonPath("$.data[0].realName").value("小明真名"))
                .andExpect(jsonPath("$.data[0].grade").value("七年级"));
    }

    @Test
    void applyByStudentNumber() throws Exception {
        insertUser("13700000021", "PARENT", "爷爷");
        String grandpa = login("13700000021", DEMO_PASSWORD);
        apply(grandpa, "S2026001", "祖辈").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.binding.studentId").value(1))
                .andExpect(jsonPath("$.data.binding.status").value("PENDING"));
        assertThat(notices(1, "BIND_REQUEST")).isEqualTo(1);
    }

    @Test
    void unknownAccountTeacherAccountAndBadInput() throws Exception {
        String parent = parentToken();
        // E1 手机号未注册
        apply(parent, "13600009999", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("该手机号未注册，请确认后重试"));
        apply(parent, "NO-SUCH-NO", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"));
        apply(parent, TEACHER_PHONE, null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NOT_STUDENT"));
        // 已注销的学生账号按未注册处理
        insertUser("13600000012", "STUDENT", "已注销");
        jdbc.update("UPDATE `user` SET deleted_at = NOW() WHERE phone = '13600000012'");
        apply(parent, "13600000012", null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STUDENT_NOT_FOUND"));
        apply(parent, " ", null).andExpect(status().isBadRequest());
        apply(parent, "13800000001", "一二三四五六七八九十一二三四五六七").andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_binding", Integer.class)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 人数上限

    @Test
    void studentParentLimit_2_3_4() throws Exception {
        String child = studentToken(); // 已有家长 3
        insertUser("13700000031", "PARENT", "家长二");
        insertUser("13700000032", "PARENT", "家长三");
        insertUser("13700000033", "PARENT", "家长四");
        String p2 = login("13700000031", DEMO_PASSWORD);
        String p3 = login("13700000032", DEMO_PASSWORD);
        String p4 = login("13700000033", DEMO_PASSWORD);

        confirm(child, applyOk(p2, STUDENT_PHONE)).andExpect(status().isOk()); // 第 2 位
        // 已有 2 位时第 3、4 位都还能发起
        long third = applyOk(p3, STUDENT_PHONE);
        long fourth = applyOk(p4, STUDENT_PHONE);
        confirm(child, third).andExpect(status().isOk()); // 第 3 位
        // 第 4 位：确认时再校验一次
        confirm(child, fourth).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARENT_LIMIT"));
        // 第 4 位重新发起被直接拒绝（E2）
        del(P + "/" + fourth, p4).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_BOUND"));
        jdbc.update("UPDATE family_binding SET status = 'REJECTED' WHERE id = ?", fourth);
        apply(p4, STUDENT_PHONE, null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PARENT_LIMIT"))
                .andExpect(jsonPath("$.message").value("该学生已达到 3 位家长的绑定上限"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_binding WHERE student_id = 1 AND status = 'BOUND'",
                Integer.class)).isEqualTo(3);
    }

    @Test
    void parentChildLimit_4_5_6() throws Exception {
        String parent = parentToken(); // 已绑定学生 1
        for (int i = 1; i <= 3; i++) {
            insertBound(3, insertUser("1360000010" + i, "STUDENT", "孩子" + i));
        }
        getWith("/api/parent/children", parent).andExpect(jsonPath("$.data.length()").value(4));

        insertUser("13600000105", "STUDENT", "孩子5");
        confirm(login("13600000105", DEMO_PASSWORD), applyOk(parent, "13600000105")).andExpect(status().isOk());
        getWith("/api/parent/children", parent).andExpect(jsonPath("$.data.length()").value(5));

        insertUser("13600000106", "STUDENT", "孩子6");
        apply(parent, "13600000106", null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHILD_LIMIT"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_binding WHERE parent_id = 3", Integer.class)).isEqualTo(5);
    }

    @Test
    void pendingRequestCannotBeConfirmedOnceParentReachedFive() throws Exception {
        String parent = parentToken();
        insertUser("13600000201", "STUDENT", "待确认");
        long id = applyOk(parent, "13600000201"); // 此时 1 个孩子，可以发起
        for (int i = 1; i <= 4; i++) {
            insertBound(3, insertUser("1360000030" + i, "STUDENT", "后绑" + i));
        }
        confirm(login("13600000201", DEMO_PASSWORD), id).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHILD_LIMIT"));
    }

    // ------------------------------------------------------------------ 24 小时边界

    @Test
    void expiryBoundary_2359_2400_2401() throws Exception {
        String parent = parentToken();
        long[] ids = new long[3];
        String[] kids = new String[3];
        int[] minutes = {23 * 60 + 59, 24 * 60, 24 * 60 + 1};
        for (int i = 0; i < 3; i++) {
            String phone = "1360000040" + i;
            insertUser(phone, "STUDENT", "边界" + i);
            ids[i] = applyOk(parent, phone);
            kids[i] = login(phone, DEMO_PASSWORD);
            // 把申请时间往前拨：expire_at 仍是 apply_at + 24 小时
            jdbc.update("UPDATE family_binding SET apply_at = DATE_SUB(NOW(), INTERVAL ? MINUTE), "
                    + "expire_at = DATE_ADD(apply_at, INTERVAL 24 HOUR) WHERE id = ?", minutes[i], ids[i]);
        }
        // 23:59 还能确认
        confirm(kids[0], ids[0]).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("BOUND"));
        // 24:00、24:01 已失效（E4）
        confirm(kids[1], ids[1]).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BIND_EXPIRED"));
        postJson(S + "/" + ids[2] + "/reject", kids[2], Map.of()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BIND_EXPIRED"));

        // 孩子端不再显示失效的申请；家长端显示"已失效"，库里也改为 EXPIRED
        getWith(S, kids[1]).andExpect(jsonPath("$.data.length()").value(0));
        JsonNode list = body(getWith(P, parent)).at("/data");
        assertThat(list.findValues("status").stream().map(JsonNode::asText).toList())
                .containsExactlyInAnyOrder("BOUND", "BOUND", "EXPIRED", "EXPIRED");
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE id = ?", String.class, ids[2])).isEqualTo("EXPIRED");

        // 失效后家长可重新发起，重新计时 24 小时并再次通知
        long kid1 = jdbc.queryForObject("SELECT student_id FROM family_binding WHERE id = ?", Long.class, ids[1]);
        apply(parent, "13600000401", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.binding.id").value(ids[1]))
                .andExpect(jsonPath("$.data.binding.status").value("PENDING"));
        assertThat(jdbc.queryForObject("SELECT TIMESTAMPDIFF(MINUTE, NOW(), expire_at) FROM family_binding WHERE id = ?",
                Integer.class, ids[1])).isBetween(24 * 60 - 1, 24 * 60);
        assertThat(notices(kid1, "BIND_REQUEST")).isEqualTo(2);
        confirm(kids[1], ids[1]).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ 拒绝、重复申请

    @Test
    void rejectThenReapply() throws Exception {
        insertUser("13700000041", "PARENT", "舅舅");
        long uncleId = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = '13700000041'", Long.class);
        String uncle = login("13700000041", DEMO_PASSWORD);
        String child = studentToken();
        long id = applyOk(uncle, STUDENT_PHONE);

        postJson(S + "/" + id + "/reject", child, Map.of("reason", "不认识")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        // E3：家长端提示"对方已拒绝本次绑定"
        assertThat(jdbc.queryForObject("SELECT title FROM notification WHERE receiver_id = ? AND sub_type = 'BIND_REJECTED'",
                String.class, uncleId)).isEqualTo("对方已拒绝本次绑定");
        getWith(P, uncle).andExpect(jsonPath("$.data[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.data[0].rejectReason").value("不认识"));
        getWith(S, child).andExpect(jsonPath("$.data.length()").value(1)); // 只剩已绑定的家长 3
        confirm(child, id).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_HANDLED"));
        getWith("/api/parent/children/1/wrong-questions", uncle).andExpect(status().isForbidden());

        // 拒绝后可以重新申请：复用原记录，清掉拒绝原因
        apply(uncle, STUDENT_PHONE, "其他监护人").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.binding.id").value(id))
                .andExpect(jsonPath("$.data.binding.status").value("PENDING"))
                .andExpect(jsonPath("$.data.binding.rejectReason").doesNotExist());
        assertThat(notices(1, "BIND_REQUEST")).isEqualTo(2);
        confirm(child, id).andExpect(status().isOk());
        getWith("/api/parent/children/1/wrong-questions", uncle).andExpect(status().isOk());
    }

    @Test
    void duplicateRequestIsIdempotent() throws Exception {
        insertUser("13600000051", "STUDENT", "小红");
        long kid = jdbc.queryForObject("SELECT id FROM `user` WHERE phone = '13600000051'", Long.class);
        String parent = parentToken();
        long id = applyOk(parent, "13600000051");
        // E5：再次提交返回"审核中"，不重复发通知
        apply(parent, "13600000051", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.binding.id").value(id))
                .andExpect(jsonPath("$.data.message").value("申请审核中，等待孩子确认"));
        assertThat(notices(kid, "BIND_REQUEST")).isEqualTo(1);

        confirm(login("13600000051", DEMO_PASSWORD), id).andExpect(status().isOk());
        apply(parent, "NO0051", null).andExpect(status().isOk()) // 换成学号再发一次
                .andExpect(jsonPath("$.data.duplicate").value(true))
                .andExpect(jsonPath("$.data.binding.status").value("BOUND"));
        assertThat(notices(kid, "BIND_REQUEST")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM family_binding WHERE student_id = ?", Integer.class, kid)).isEqualTo(1);
    }

    // ------------------------------------------------------------------ 解绑

    @Test
    void parentUnbindsWithConfirmAndLosesAccessImmediately() throws Exception {
        String parent = parentToken();
        long id = seedBindingId();
        int parentHistory = jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3", Integer.class);

        del(P + "/" + id, parent).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFIRM_REQUIRED"));
        getWith("/api/parent/children/1/wrong-questions", parent).andExpect(status().isOk());

        del(P + "/" + id + "?confirm=true", parent).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE id = ?", String.class, id)).isEqualTo("UNBOUND");
        assertThat(jdbc.queryForObject("SELECT unbind_at IS NOT NULL FROM family_binding WHERE id = ?", Boolean.class, id)).isTrue();
        // E7：立即失去可见权限；历史消息保留
        getWith("/api/parent/children/1/wrong-questions", parent).andExpect(status().isForbidden());
        getWith("/api/parent/children/1/plan", parent).andExpect(status().isForbidden());
        getWith("/api/parent/children", parent).andExpect(jsonPath("$.data.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification WHERE receiver_id = 3", Integer.class))
                .isEqualTo(parentHistory);
        assertThat(notices(1, "BIND_UNBOUND")).isEqualTo(1);
        getWith(S, studentToken()).andExpect(jsonPath("$.data.length()").value(0));
        getWith(P, parent).andExpect(jsonPath("$.data[0].status").value("UNBOUND"));

        del(P + "/" + id + "?confirm=true", parent).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_BOUND"));
    }

    @Test
    void studentUnbindsParentAndParentCanApplyAgain() throws Exception {
        String child = studentToken();
        String parent = parentToken();
        long id = body(getWith(S, child)).at("/data/0/id").asLong();
        assertThat(id).isEqualTo(seedBindingId());

        del(S + "/" + id, child).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFIRM_REQUIRED"));
        del(S + "/" + id + "?confirm=true", child).andExpect(status().isOk());
        assertThat(notices(3, "BIND_UNBOUND")).isEqualTo(1);
        getWith("/api/parent/children/1/reports", parent).andExpect(status().isForbidden());
        getWith("/api/parent/children/1/wrong-questions", parent).andExpect(status().isForbidden());

        apply(parent, STUDENT_PHONE, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.binding.status").value("PENDING"));
        confirm(child, id).andExpect(status().isOk());
        getWith("/api/parent/children/1/wrong-questions", parent).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------ 越权

    @Test
    void othersCannotHandleSomeoneElsesBinding() throws Exception {
        long id = seedBindingId();
        insertUser("13600000061", "STUDENT", "别的学生");
        insertUser("13700000061", "PARENT", "别的家长");
        String otherKid = login("13600000061", DEMO_PASSWORD);
        String otherParent = login("13700000061", DEMO_PASSWORD);

        // 别人的绑定与不存在的绑定都是 403（S7）
        del(S + "/" + id + "?confirm=true", otherKid).andExpect(status().isForbidden());
        del(P + "/" + id + "?confirm=true", otherParent).andExpect(status().isForbidden());
        del(P + "/999999?confirm=true", otherParent).andExpect(status().isForbidden());

        // 别的学生不能替孩子确认 / 拒绝
        long pending = applyOk(otherParent, STUDENT_PHONE);
        confirm(otherKid, pending).andExpect(status().isForbidden());
        postJson(S + "/" + pending + "/reject", otherKid, Map.of()).andExpect(status().isForbidden());
        confirm(otherKid, 999999).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE id = ?", String.class, pending)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE id = ?", String.class, id)).isEqualTo("BOUND");
        getWith(P, otherParent).andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void parentCannotConfirmOwnRequestOrCallStudentWriteEndpoints() throws Exception {
        // E8 / 决策 D1：家长只能发起与解绑，确认必须由孩子本人完成，学生端写接口一律 403
        insertUser("13600000071", "STUDENT", "小刚");
        String parent = parentToken();
        long id = applyOk(parent, "13600000071");
        confirm(parent, id).andExpect(status().isForbidden());
        postJson(S + "/" + id + "/reject", parent, Map.of()).andExpect(status().isForbidden());
        getWith(S, parent).andExpect(status().isForbidden());
        postJson("/api/student/practice/1/submit", parent, Map.of("batchNo", "x", "answers", List.of())).andExpect(status().isForbidden());
        postJson("/api/student/wrong-questions/batch-delete", parent, Map.of("ids", List.of(1))).andExpect(status().isForbidden());
        postJson("/api/student/plans/1/abandon", parent, Map.of()).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT status FROM family_binding WHERE id = ?", String.class, id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("SELECT status FROM study_plan WHERE id = 1", Integer.class)).isEqualTo(1);

        // 反过来，学生 / 教师也不能调家长的绑定接口
        apply(studentToken(), STUDENT_PHONE, null).andExpect(status().isForbidden());
        getWith(P, teacherToken()).andExpect(status().isForbidden());
    }
}
