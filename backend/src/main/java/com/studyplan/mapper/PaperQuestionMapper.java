package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.PaperQuestion;

@Mapper
public interface PaperQuestionMapper extends BaseMapper<PaperQuestion> {
}
