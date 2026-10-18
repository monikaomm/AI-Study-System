package com.studyplan.mapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 成绩与成长档案用的统计查询（UC-S-03 / UC-S-14），只读，不对应单张表 */
@Mapper
public interface GrowthMapper {

    /**
     * 有学习行为的日期：交卷作答、方案打卡、拍照 / 手动录错题、向 AI 提问（任一项即算当天学习过）
     */
    @Select("""
            SELECT d FROM (
              SELECT DATE(submit_at) AS d FROM answer_record WHERE student_id = #{sid} AND submit_at IS NOT NULL
              UNION SELECT checkin_date FROM plan_checkin WHERE student_id = #{sid}
              UNION SELECT DATE(first_at) FROM wrong_question
                     WHERE student_id = #{sid} AND source IN ('PHOTO', 'MANUAL') AND deleted_at IS NULL
              UNION SELECT DATE(create_time) FROM qa_record WHERE student_id = #{sid}
            ) t ORDER BY d
            """)
    List<LocalDate> activeDays(@Param("sid") Long studentId);

    /**
     * 每份交过的卷子（练习 / 作业）一行：得分合计、待批阅题数、已判对题数、作答题数、首次交卷时间。
     * type 为空表示两种都要；按交卷时间倒序分页。
     */
    @Select("""
            <script>
            SELECT a.paper_id AS paperId, p.type AS type, p.title AS title, p.total_score AS totalScore,
                   MIN(a.submit_at) AS submitAt, COALESCE(SUM(a.score), 0) AS score,
                   SUM(CASE WHEN a.grade_status = 1 THEN 1 ELSE 0 END) AS pending,
                   SUM(CASE WHEN a.is_correct = 1 THEN 1 ELSE 0 END) AS correct,
                   COUNT(*) AS answered
              FROM answer_record a JOIN paper p ON p.id = a.paper_id
             WHERE a.student_id = #{sid}
               <if test="type != null"> AND p.type = #{type} </if>
             GROUP BY a.paper_id, p.type, p.title, p.total_score
             ORDER BY submitAt DESC, a.paper_id DESC
             <if test="limit != null"> LIMIT #{limit} OFFSET #{offset} </if>
            </script>
            """)
    List<Map<String, Object>> paperScores(@Param("sid") Long studentId, @Param("type") String type,
                                          @Param("limit") Long limit, @Param("offset") Long offset);

    @Select("""
            <script>
            SELECT COUNT(DISTINCT a.paper_id) FROM answer_record a JOIN paper p ON p.id = a.paper_id
             WHERE a.student_id = #{sid} <if test="type != null"> AND p.type = #{type} </if>
            </script>
            """)
    long countPapers(@Param("sid") Long studentId, @Param("type") String type);
}
