package com.studyplan.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.studyplan.common.BizException;
import com.studyplan.dto.AnalysisDtos.KnowledgePointStat;
import com.studyplan.dto.AnalysisDtos.WeaknessReport;
import com.studyplan.entity.FamilyBinding;
import com.studyplan.entity.Notification;
import com.studyplan.entity.Report;
import com.studyplan.entity.User;
import com.studyplan.entity.UserVisibility;
import com.studyplan.mapper.FamilyBindingMapper;
import com.studyplan.mapper.NotificationMapper;
import com.studyplan.mapper.ReportMapper;
import com.studyplan.mapper.UserMapper;
import com.studyplan.mapper.UserVisibilityMapper;

/** 周报通知必须与报告详情使用同一套家长授权规则；无需数据库即可验证。 */
class ReportPrivacyTest {

    private final FamilyBindingMapper bindings = mock(FamilyBindingMapper.class);
    private final UserVisibilityMapper visibility = mock(UserVisibilityMapper.class);
    private final NotificationMapper notifications = mock(NotificationMapper.class);
    private final ReportMapper reports = mock(ReportMapper.class);
    private final UserMapper users = mock(UserMapper.class);
    private final AnalysisService analysis = mock(AnalysisService.class);
    private final PlanService plans = mock(PlanService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ParentAccessService access = new ParentAccessService(bindings, visibility, objectMapper);
    private ReportService service;

    @BeforeEach
    void prepareWeeklyReport() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-02T00:00:00Z"), ZoneId.of("Asia/Shanghai"));
        service = new ReportService(reports, users, bindings, notifications, analysis, plans,
                access, objectMapper, clock, new org.springframework.transaction.support.TransactionTemplate(
                        mock(org.springframework.transaction.PlatformTransactionManager.class)));
        User student = new User();
        student.setId(1L);
        student.setNickname("小明");
        when(users.selectList(any())).thenReturn(List.of(student));
        AnalysisService.Range range = new AnalysisService.Range("WEEK",
                java.time.LocalDateTime.of(2026, 10, 26, 0, 0),
                java.time.LocalDateTime.of(2026, 11, 2, 0, 0));
        when(analysis.lastWeek()).thenReturn(range);
        KnowledgePointStat weak = new KnowledgePointStat(2L, "根的判别式", "一元二次方程", 1L, "数学",
                3, 3, BigDecimal.valueOf(3), 3, BigDecimal.ZERO, BigDecimal.valueOf(0.25), true, "复习");
        when(analysis.analyze(eq(1L), eq(range), anyInt())).thenReturn(new WeaknessReport(
                "WEEK", range.from().toLocalDate(), range.to().toLocalDate().minusDays(1), true, null,
                3, 3, BigDecimal.ZERO, 0, List.of(), List.of(weak), List.of(weak), "复习", 3));
        when(reports.insert(any(Report.class))).thenAnswer(invocation -> {
            invocation.<Report>getArgument(0).setId(100L);
            return 1;
        });
    }

    static Stream<Arguments> scopes() {
        return Stream.of(
                Arguments.of("关闭单独授权", "{\"report\":false}", null, false),
                Arguments.of("关闭默认授权", null, "{\"report\":false}", false),
                Arguments.of("正常授权", "{\"report\":true}", null, true),
                Arguments.of("单独开放优先于默认关闭", "{\"report\":true}", "{\"report\":false}", true),
                Arguments.of("单独关闭优先于默认开放", "{\"report\":false}", "{\"report\":true}", false),
                Arguments.of("未设置沿用默认开放", null, null, true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scopes")
    void weeklyNotificationFollowsReportPermission(String name, String ownScope, String defaultScope,
                                                   boolean allowed) {
        FamilyBinding parent = boundParent(3L, ownScope);
        when(bindings.selectList(any())).thenReturn(List.of(parent));
        when(bindings.selectOne(any())).thenReturn(parent);
        if (defaultScope != null) {
            UserVisibility row = new UserVisibility();
            row.setStudentId(1L);
            row.setScopeJson(defaultScope);
            when(visibility.selectOne(any())).thenReturn(row);
        }

        assertThat(service.generateWeeklyForAll()).isEqualTo(1);
        // 未授权只抑制通知，不能中断学生本人的周报生成。
        verify(reports).insert(any(Report.class));
        if (allowed) {
            ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
            verify(notifications).insert(sent.capture());
            assertThat(sent.getValue().getReceiverId()).isEqualTo(3L);
            assertThat(sent.getValue().getType()).isEqualTo("WEEKLY");
            assertThat(sent.getValue().getBizId()).isEqualTo(100L);
            assertThat(sent.getValue().getContent()).contains("3 道", "根的判别式");
            access.requireChild(3L, 1L, ParentAccessService.Scope.report);
        } else {
            verify(notifications, never()).insert(any(Notification.class));
            assertThatThrownBy(() -> access.requireChild(3L, 1L, ParentAccessService.Scope.report))
                    .isInstanceOfSatisfying(BizException.class,
                            error -> assertThat(error.getCode()).isEqualTo("SCOPE_HIDDEN"));
        }
    }

    @Test
    void hiddenParentDoesNotPreventOtherParentsFromBeingNotified() {
        FamilyBinding hidden = boundParent(3L, "{\"report\":false}");
        FamilyBinding visible = boundParent(5L, "{\"report\":true}");
        when(bindings.selectList(any())).thenReturn(List.of(hidden, visible));
        when(bindings.selectOne(any())).thenReturn(hidden, visible);

        assertThat(service.generateWeeklyForAll()).isEqualTo(1);

        ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).insert(sent.capture());
        assertThat(sent.getValue().getReceiverId()).isEqualTo(5L);
        verify(reports).insert(any(Report.class));
    }

    @Test
    void bindingRemovedBeforeDeliveryDoesNotReceiveNotification() {
        when(bindings.selectList(any())).thenReturn(List.of(boundParent(3L, null)));
        when(bindings.selectOne(any())).thenReturn(null);

        assertThat(service.generateWeeklyForAll()).isEqualTo(1);

        verify(notifications, never()).insert(any(Notification.class));
        assertThatThrownBy(() -> access.requireChild(3L, 1L, ParentAccessService.Scope.report))
                .isInstanceOfSatisfying(BizException.class,
                        error -> assertThat(error.getCode()).isEqualTo("FORBIDDEN"));
    }

    private static FamilyBinding boundParent(Long parentId, String scope) {
        FamilyBinding binding = new FamilyBinding();
        binding.setStudentId(1L);
        binding.setParentId(parentId);
        binding.setStatus("BOUND");
        binding.setVisibilityScope(scope);
        return binding;
    }
}
