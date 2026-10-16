package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("user_visibility")
public class UserVisibility {
    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 学生用户ID */
    private Long studentId;
    /** 指定家长ID；NULL 表示对该生所有家长的默认设置 */
    private Long parentId;
    /** 可见范围：{"wrong":true,"report":true,"plan":true,"qa":true}，false 表示不开放该部分 */
    private String scopeJson;
    /** 唯一键专用：parent_id 为 NULL 时取 0（自动生成，勿写入） */
    @TableField(insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private Long parentKey;
    /** 创建时间 */
    private LocalDateTime createTime;
    /** 更新时间 */
    private LocalDateTime updateTime;
}
