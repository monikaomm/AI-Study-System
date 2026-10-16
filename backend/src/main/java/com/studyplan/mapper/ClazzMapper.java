package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Clazz;

@Mapper
public interface ClazzMapper extends BaseMapper<Clazz> {

    /** 成员数缓存 = 已通过的成员数（发布作业时校验"班级无学生"用，UC-T-07 E1） */
    @Update("""
            UPDATE clazz SET member_count =
              (SELECT COUNT(*) FROM class_member WHERE clazz_id = #{clazzId} AND join_status = 1)
             WHERE id = #{clazzId}
            """)
    int refreshMemberCount(@Param("clazzId") Long clazzId);
}
