package com.studyplan.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import com.studyplan.common.BizException;
import com.studyplan.config.AppProperties;
import com.studyplan.entity.*;
import com.studyplan.mapper.*;

class PlanFlowServiceTest {
    private final StudyPlanMapper plans = mock(StudyPlanMapper.class);
    private final PlanTaskMapper tasks = mock(PlanTaskMapper.class);
    private final NotificationMapper notifications = mock(NotificationMapper.class);
    private final ClassMemberMapper members = mock(ClassMemberMapper.class);
    private final ClazzMapper classes = mock(ClazzMapper.class);
    private final WrongQuestionMapper wrongs = mock(WrongQuestionMapper.class);
    private final WrongBookService wrongBook = mock(WrongBookService.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final PlanService service = new PlanService(plans, tasks, mock(PlanCheckinMapper.class), notifications,
            mock(QuestionMapper.class), mock(UserMapper.class), mock(AnalysisService.class), catalog,
            mock(PracticeService.class), new AppProperties(), Clock.systemUTC());

    @BeforeEach
    void setup() {
        var configuration = new com.baomidou.mybatisplus.core.MybatisConfiguration();
        for (Class<?> entity : List.of(Clazz.class, WrongQuestion.class)) {
            var assistant = new org.apache.ibatis.builder.MapperBuilderAssistant(configuration, entity.getName());
            assistant.setCurrentNamespace(entity.getName());
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, entity);
        }
        ReflectionTestUtils.setField(service, "classMembers", members);
        ReflectionTestUtils.setField(service, "classes", classes);
        ReflectionTestUtils.setField(service, "wrongQuestions", wrongs);
        ReflectionTestUtils.setField(service, "wrongBook", wrongBook);
    }

    @Test
    void notificationRequiresRecipientRecordBeforeResolvingStudent() {
        when(notifications.selectCount(any())).thenReturn(0L);
        assertThatThrownBy(() -> service.adjustmentTarget(2L, 1L)).isInstanceOf(BizException.class);
        verifyNoInteractions(plans, members, classes);
    }

    @Test
    void historicalNotificationStillRequiresCurrentTeacherRelationship() {
        when(notifications.selectCount(any())).thenReturn(1L);
        StudyPlan plan = new StudyPlan(); plan.setId(1L); plan.setStudentId(7L); plan.setStatus(0);
        when(plans.selectById(1L)).thenReturn(plan);
        when(members.selectList(any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.adjustmentTarget(2L, 1L)).isInstanceOf(BizException.class);
        ClassMember member = new ClassMember(); member.setClazzId(3L);
        when(members.selectList(any())).thenReturn(List.of(member));
        Clazz clazz = new Clazz(); clazz.setId(3L);
        when(classes.selectList(any())).thenReturn(List.of(clazz));
        var target = service.adjustmentTarget(2L, 1L);
        assertThat(target.studentId()).isEqualTo(7L);
        assertThat(target.planId()).isEqualTo(1L);
        assertThat(target.clazzId()).isEqualTo(3L);
    }

    @Test
    void reviewCardRejectsOtherStudentsBeforeReadingContent() {
        PlanTask task = new PlanTask(); task.setId(9L); task.setPlanId(1L); task.setTaskType("REVIEW");
        when(tasks.selectById(9L)).thenReturn(task);
        StudyPlan plan = new StudyPlan(); plan.setStudentId(7L);
        when(plans.selectById(1L)).thenReturn(plan);
        assertThatThrownBy(() -> service.reviewCard(8L, 9L)).isInstanceOf(BizException.class);
        verifyNoInteractions(catalog, wrongs, wrongBook);
    }

    @Test
    void completedPlanCanReadReviewCardWithoutWritingProgress() {
        PlanTask task = new PlanTask(); task.setId(9L); task.setPlanId(1L); task.setKpId(2L); task.setTaskType("REVIEW");
        when(tasks.selectById(9L)).thenReturn(task);
        StudyPlan plan = new StudyPlan(); plan.setStudentId(7L); plan.setStatus(2);
        when(plans.selectById(1L)).thenReturn(plan);
        KnowledgePoint kp = new KnowledgePoint(); kp.setId(2L); kp.setName("判别式");
        when(catalog.kpMap(List.of(2L))).thenReturn(java.util.Map.of(2L, kp));
        when(catalog.subtreeIds(kp)).thenReturn(List.of(2L));
        when(wrongs.selectList(any())).thenReturn(List.of());
        assertThat(service.reviewCard(7L, 9L).kpName()).isEqualTo("判别式");
        verify(plans, never()).update(any(), any());
        verify(tasks, never()).update(any(), any());
    }
}
