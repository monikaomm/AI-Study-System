package com.studyplan.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Question;

@Mapper
public interface QuestionMapper extends BaseMapper<Question> {

    /**
     * 学生可练习的题目池：公共题 + 自己已加入班级的班级题；排除已下架与审核拒绝的题。
     * kpIds 为空表示不限知识点；否则按 question_kp 关联匹配（含子知识点，由调用方展开）。
     */
    String POOL_WHERE = """
            q.subject_id = #{subjectId}
              AND q.deleted_at IS NULL
              AND q.audit_status IN (1, 2)
              AND (q.source = 'PUBLIC'
                   OR (q.source = 'CLASS' AND q.clazz_id IN (
                         SELECT cm.clazz_id FROM class_member cm
                          WHERE cm.student_id = #{studentId} AND cm.join_status = 1)))
              <if test="kpIds != null and kpIds.size() > 0">
                AND q.id IN (SELECT qk.question_id FROM question_kp qk WHERE qk.kp_id IN
                  <foreach collection="kpIds" item="k" open="(" separator="," close=")">#{k}</foreach>)
              </if>
            """;

    @Select("<script>SELECT COUNT(*) FROM question q WHERE " + POOL_WHERE + "</script>")
    long countPracticePool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                           @Param("kpIds") List<Long> kpIds);

    @Select("<script>SELECT q.* FROM question q WHERE " + POOL_WHERE + " ORDER BY RAND() LIMIT #{limit}</script>")
    List<Question> selectPracticePool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                                      @Param("kpIds") List<Long> kpIds, @Param("limit") int limit);
}
