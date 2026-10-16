package com.studyplan.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.WrongCategory;

/**
 * wrong_category 是 wrong_question 的计数缓存。
 * 不做 +1 / -1 增量维护（删除、恢复、合并、改知识点都要各算一遍，容易漂移），
 * 而是每次错题变动后按该学生全量重算：统计口径 = 已确认 且 未删除。
 */
@Mapper
public interface WrongCategoryMapper extends BaseMapper<WrongCategory> {

    @Delete("DELETE FROM wrong_category WHERE student_id = #{studentId}")
    int deleteByStudent(@Param("studentId") Long studentId);

    @Insert("""
            INSERT INTO wrong_category (student_id, subject_id, type, chapter, cnt)
            SELECT student_id, subject_id, question_type, COALESCE(NULLIF(chapter, ''), '未分类'), COUNT(*)
              FROM wrong_question
             WHERE student_id = #{studentId}
               AND recognize_status = 1
               AND deleted_at IS NULL
               AND subject_id IS NOT NULL
               AND question_type IS NOT NULL
             GROUP BY student_id, subject_id, question_type, COALESCE(NULLIF(chapter, ''), '未分类')
            """)
    int rebuildForStudent(@Param("studentId") Long studentId);
}
