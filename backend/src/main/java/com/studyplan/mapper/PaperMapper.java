package com.studyplan.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Paper;

@Mapper
public interface PaperMapper extends BaseMapper<Paper> {

    /** 提交时锁住试卷行：同一份卷子的重复 / 并发提交排队执行，后到的请求直接拿到首次结果（UC-S-02 E4） */
    @Select("SELECT * FROM paper WHERE id = #{id} FOR UPDATE")
    Paper selectByIdForUpdate(@Param("id") Long id);

    /**
     * 编辑草稿前的"比较并递增版本"（UC-T-06 E5）：版本号就是 update_time。
     * DATETIME 只精确到秒，同一秒内两次编辑会得到同一个值，所以新值至少比旧值大 1 秒，保证每次编辑版本都变化。
     * 返回 0 表示版本已变（被别人改过）或试卷已不是草稿。
     */
    @Update("""
            UPDATE paper SET update_time = GREATEST(#{now}, update_time + INTERVAL 1 SECOND)
             WHERE id = #{id} AND update_time = #{version} AND status = 0
            """)
    int bumpDraftVersion(@Param("id") Long id, @Param("version") LocalDateTime version, @Param("now") LocalDateTime now);
}
