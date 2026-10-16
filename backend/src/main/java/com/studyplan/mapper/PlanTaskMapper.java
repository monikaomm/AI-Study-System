package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.PlanTask;

@Mapper
public interface PlanTaskMapper extends BaseMapper<PlanTask> {
}
