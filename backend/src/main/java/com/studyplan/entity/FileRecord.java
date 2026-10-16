package com.studyplan.entity;

import java.time.LocalDateTime;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import lombok.Data;

@Data
@TableName("file_record")
public class FileRecord {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ownerId;
    private String bizType;
    /** 存储键（相对上传根目录的路径），不直接暴露给前端；前端通过 /api/files/{id} 鉴权访问 */
    private String url;
    private String origName;
    private String mimeType;
    private Long sizeBytes;
    private String batchId;
    private Integer retryCount;
    private LocalDateTime nextRetryAt;
    private LocalDateTime createTime;
}
