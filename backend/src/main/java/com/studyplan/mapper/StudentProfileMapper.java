package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.StudentProfile;

@Mapper
public interface StudentProfileMapper extends BaseMapper<StudentProfile> {
}
