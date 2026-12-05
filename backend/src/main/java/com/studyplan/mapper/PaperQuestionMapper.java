package com.studyplan.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.PaperQuestion;

@Mapper
public interface PaperQuestionMapper extends BaseMapper<PaperQuestion> {

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM paper_question pq JOIN paper p ON p.id = pq.paper_id
                 WHERE pq.question_id = #{questionId} AND p.type = 'HOMEWORK' AND p.creator_id = #{teacherId}
            )
            """)
    boolean inTeacherPaper(@Param("teacherId") Long teacherId, @Param("questionId") Long questionId);

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM paper_question pq JOIN paper p ON p.id = pq.paper_id
                 WHERE pq.question_id = #{questionId}
                   AND ((p.type = 'PRACTICE' AND p.creator_id = #{studentId})
                     OR (p.type = 'HOMEWORK' AND p.status IN (1, 2)
                         AND EXISTS (SELECT 1 FROM paper_student ps
                                      WHERE ps.paper_id = p.id AND ps.student_id = #{studentId})
                         AND ((p.status = 1 AND p.deadline > #{now})
                           OR EXISTS (SELECT 1 FROM answer_record ar
                                       WHERE ar.paper_id = p.id AND ar.student_id = #{studentId}))))
            )
            """)
    boolean inStudentPaper(@Param("studentId") Long studentId, @Param("questionId") Long questionId,
                           @Param("now") LocalDateTime now);
}
