package com.studyplan.mapper;

import org.apache.ibatis.annotations.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Notification;

@Mapper
public interface NotificationMapper extends BaseMapper<Notification> {
}
