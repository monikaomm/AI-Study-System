-- 考试成绩：老师手工录入的考试分数（与做题记录互补的另一条数据线）
CREATE TABLE IF NOT EXISTS `exam` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `clazz_id`    BIGINT UNSIGNED NOT NULL                COMMENT '班级',
    `subject_id`  BIGINT UNSIGNED NOT NULL                COMMENT '科目',
    `name`        VARCHAR(64)     NOT NULL                COMMENT '考试名称，如"期中考试"',
    `exam_date`   DATE            NOT NULL                COMMENT '考试日期',
    `full_score`  INT             NOT NULL DEFAULT 100    COMMENT '满分',
    `created_by`  BIGINT UNSIGNED NOT NULL                COMMENT '录入老师',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted_at`  DATETIME            NULL                COMMENT '逻辑删除时间，NULL 表示未删除',
    PRIMARY KEY (`id`),
    KEY `idx_exam_clazz` (`clazz_id`, `subject_id`, `exam_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试成绩（老师手工录入）';

CREATE TABLE IF NOT EXISTS `exam_score` (
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `exam_id`     BIGINT UNSIGNED NOT NULL                COMMENT '考试',
    `student_id`  BIGINT UNSIGNED NOT NULL                COMMENT '学生',
    `score`       DECIMAL(5,1)    NOT NULL                COMMENT '得分（允许一位小数）',
    `create_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_exam_student` (`exam_id`, `student_id`),
    KEY `idx_exam_score_student` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='考试成绩明细（一人一条）';
