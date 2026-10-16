package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.ClassMember;

@Mapper
public interface ClassMemberMapper extends BaseMapper<ClassMember> {

    /**
     * 刷新教师成员名单上的错题数缓存（UC-T-02）。口径与错题本一致：已确认且未删除。
     * 错题不区分班级，所以学生所在的每个班显示的都是他的错题总数。
     */
    @Update("""
            UPDATE class_member
               SET wrong_count = (SELECT COUNT(*) FROM wrong_question
                                   WHERE student_id = #{studentId} AND recognize_status = 1 AND deleted_at IS NULL)
             WHERE student_id = #{studentId}
            """)
    int refreshWrongCount(@Param("studentId") Long studentId);
}
