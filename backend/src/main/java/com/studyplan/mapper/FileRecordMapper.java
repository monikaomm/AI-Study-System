package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.FileRecord;

@Mapper
public interface FileRecordMapper extends BaseMapper<FileRecord> {
}
