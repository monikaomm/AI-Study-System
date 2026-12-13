package com.studyplan.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

import com.studyplan.support.ApiTestBase;

/**
 * 家长首页概况、可见范围、周报定位这三个接口的回归测试。
 * 数据来自 seed.sql：家长 13700000003 绑定学生 1（母亲），学生 1 有 1 份进行中方案（3 个任务）、
 * 1 个弱项（根的判别式）、1 份周报（新增错题 3 道），且 user_visibility 里 qa=false。
 */
class ParentOverviewApiTest extends ApiTestBase {

    @Test
    void overviewAggregatesPlanWeakAndLatestReport() throws Exception {
        mvc.perform(auth(get("/api/parent/overview"), parentToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].studentId").value(1))
                .andExpect(jsonPath("$.data[0].relation").value("母亲"))
                .andExpect(jsonPath("$.data[0].plan.totalTasks").value(3))
                .andExpect(jsonPath("$.data[0].plan.completedTasks").value(0))
                .andExpect(jsonPath("$.data[0].weak.count").value(1))
                .andExpect(jsonPath("$.data[0].weak.topKpName").value("根的判别式"))
                .andExpect(jsonPath("$.data[0].latestReport.wrongTotal").value(3));
    }

    @Test
    void overviewNeedsLoginAndParentRole() throws Exception {
        mvc.perform(get("/api/parent/overview")).andExpect(status().isUnauthorized());
        mvc.perform(auth(get("/api/parent/overview"), studentToken())).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/parent/overview"), teacherToken())).andExpect(status().isForbidden());
    }

    @Test
    void visibilityReflectsChildScopes() throws Exception {
        mvc.perform(auth(get("/api/parent/children/1/visibility"), parentToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan").value(true))
                .andExpect(jsonPath("$.data.wrong").value(true))
                .andExpect(jsonPath("$.data.report").value(true))
                .andExpect(jsonPath("$.data.qa").value(false));
    }

    @Test
    void visibilityOfUnboundChildIsForbidden() throws Exception {
        String token = parentToken();
        mvc.perform(auth(get("/api/parent/children/999999/visibility"), token)).andExpect(status().isForbidden());
        mvc.perform(auth(get("/api/parent/children/2/visibility"), token)).andExpect(status().isForbidden());
    }

    @Test
    void weeklyReportOwnerCanBeLocated() throws Exception {
        mvc.perform(auth(get("/api/parent/reports/1/owner"), parentToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.studentId").value(1))
                .andExpect(jsonPath("$.data.reportId").value(1));
    }

    @Test
    void locatingAnUnknownReportIsForbidden() throws Exception {
        mvc.perform(auth(get("/api/parent/reports/999999/owner"), parentToken())).andExpect(status().isForbidden());
    }
}
