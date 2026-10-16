package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.KnowledgePoint;

@Mapper
public interface KnowledgePointMapper extends BaseMapper<KnowledgePoint> {
}
