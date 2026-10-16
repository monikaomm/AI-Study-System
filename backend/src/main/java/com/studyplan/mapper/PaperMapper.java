package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Paper;

@Mapper
public interface PaperMapper extends BaseMapper<Paper> {

    /** 提交时锁住试卷行：同一份练习的并发提交排队执行，后到的请求直接拿到首次结果（UC-S-02 E4 幂等） */
    @Select("SELECT * FROM paper WHERE id = #{id} FOR UPDATE")
    Paper selectByIdForUpdate(@Param("id") Long id);
}
