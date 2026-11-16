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

    /** 自主练习没有教师批阅归属，只抽可即时判分的客观题；计数与抽题使用同一条件。 */
    String PRACTICE_WHERE = POOL_WHERE + " AND q.type != 'SUBJECTIVE'";

    @Select("<script>SELECT COUNT(*) FROM question q WHERE " + PRACTICE_WHERE + "</script>")
    long countPracticePool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                           @Param("kpIds") List<Long> kpIds);

    @Select("<script>SELECT q.* FROM question q WHERE " + PRACTICE_WHERE + " ORDER BY RAND() LIMIT #{limit}</script>")
    List<Question> selectPracticePool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                                      @Param("kpIds") List<Long> kpIds, @Param("limit") int limit);

    /**
     * 举一反三（UC-S-06）的同类题：与练习同一个题池，去掉原题和主观题（需要老师批阅，没有即时反馈）；
     * 不在该学生错题本里的题排在前面，不够再用错题本里的题补。
     */
    String SIMILAR_WHERE = POOL_WHERE + " AND q.id != #{excludeId} AND q.type != 'SUBJECTIVE'";

    @Select("<script>SELECT COUNT(*) FROM question q WHERE " + SIMILAR_WHERE + "</script>")
    long countSimilarPool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                          @Param("kpIds") List<Long> kpIds, @Param("excludeId") Long excludeId);

    @Select("<script>SELECT q.* FROM question q WHERE " + SIMILAR_WHERE
            + " ORDER BY (q.id IN (SELECT w.question_id FROM wrong_question w WHERE w.student_id = #{studentId}"
            + " AND w.deleted_at IS NULL AND w.question_id IS NOT NULL)), RAND() LIMIT #{limit}</script>")
    List<Question> selectSimilarPool(@Param("subjectId") Long subjectId, @Param("studentId") Long studentId,
                                     @Param("kpIds") List<Long> kpIds, @Param("excludeId") Long excludeId,
                                     @Param("limit") int limit);
}
