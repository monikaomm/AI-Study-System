package com.studyplan.mapper;

import java.util.List;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.studyplan.entity.Message;

@Mapper
public interface MessageMapper extends BaseMapper<Message> {
    @Select("""
            <script>
            SELECT COUNT(*) FROM session_member member
              JOIN message msg ON msg.session_id = member.session_id AND msg.id &gt; member.last_read_message_id
            WHERE member.user_id = #{userId} AND msg.sender_id != #{userId}
              AND member.session_id IN
              <foreach collection="sessionIds" item="id" open="(" separator="," close=")">#{id}</foreach>
            </script>
            """)
    long countGroupUnread(@Param("userId") Long userId, @Param("sessionIds") List<Long> sessionIds);
}
