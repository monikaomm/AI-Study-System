-- 历史评语保留，未知作者不猜测。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='report' AND COLUMN_NAME='teacher_comment_author_id')=0, 'ALTER TABLE report ADD COLUMN teacher_comment_author_id BIGINT UNSIGNED NULL', 'DO 0');
PREPARE migration_step FROM @ddl; EXECUTE migration_step; DEALLOCATE PREPARE migration_step;

-- 先用 NULL 标记尚未初始化的成员，执行中断时可重跑并保留已记录的进度。
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='session_member' AND COLUMN_NAME='last_read_message_id')=0, 'ALTER TABLE session_member ADD COLUMN last_read_message_id BIGINT UNSIGNED NULL', 'DO 0');
PREPARE migration_step FROM @ddl; EXECUTE migration_step; DEALLOCATE PREPARE migration_step;
UPDATE session_member sm JOIN `session` s ON s.id=sm.session_id
SET sm.last_read_message_id = CASE WHEN s.type='GROUP'
    THEN (SELECT COALESCE(MAX(m.id), 0) FROM message m WHERE m.session_id=s.id) ELSE 0 END
WHERE sm.last_read_message_id IS NULL;
SET @ddl = IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='session_member' AND COLUMN_NAME='last_read_message_id' AND IS_NULLABLE='YES')=1, 'ALTER TABLE session_member MODIFY COLUMN last_read_message_id BIGINT UNSIGNED NOT NULL DEFAULT 0', 'DO 0');
PREPARE migration_step FROM @ddl; EXECUTE migration_step; DEALLOCATE PREPARE migration_step;
