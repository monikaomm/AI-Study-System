-- =============================================================================
-- 数据库验证脚本（在已执行 schema.sql + seed.sql 的库上运行）
-- 用法：由 run-verify.ps1 自动调用；也可手动：
--   mysql -u root -p --default-character-set=utf8mb4 --table --force study_plan_verify < verify.sql
--
-- 内容：
--   S 组  结构检查：表数量、引擎、字符集、外键、唯一键 / 索引、软删除字段
--   D 组  种子数据检查：各表行数、密码哈希、冗余 / 缓存字段与明细是否一致
--   B 组  约束行为测试：唯一键、外键、删除保护是否真的拦截非法数据（期望报错）
--   C 组  业务行为测试：计数 upsert、软删除、手机号墓碑释放、utf8mb4 往返
--   R 组  回滚后复查：测试数据没有残留
-- B / C 组全部在一个事务里执行，最后 ROLLBACK，不会改动种子数据。
-- 结果汇总在最后两张表：总数 / 通过 / 失败，以及逐项明细。
-- =============================================================================

SET NAMES utf8mb4;

SELECT VERSION() AS mysql_version, DATABASE() AS current_db,
       @@character_set_database AS db_charset, @@collation_database AS db_collation,
       @@sql_mode AS sql_mode;

-- 结果表用 InnoDB：MySQL 26.x 拒绝同一事务同时写 InnoDB 和 MEMORY 表（error 6414）。
-- 事务内写入的结果会被 ROLLBACK 撤销，所以回滚前先存进变量，回滚后再写回（见 B/C 组末尾）
DROP TEMPORARY TABLE IF EXISTS _vr;
CREATE TEMPORARY TABLE _vr (
  seq      INT AUTO_INCREMENT PRIMARY KEY,
  test_id  VARCHAR(8),
  item     VARCHAR(100),
  expected VARCHAR(60),
  actual   VARCHAR(200),
  result   VARCHAR(4)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

DROP PROCEDURE IF EXISTS _v_check;
DROP PROCEDURE IF EXISTS _v_expect_err;
DROP PROCEDURE IF EXISTS _v_expect_ok;

DELIMITER $$

-- 比较期望值与实际值
CREATE PROCEDURE _v_check(IN p_id VARCHAR(8), IN p_item VARCHAR(100), IN p_expected VARCHAR(60), IN p_actual VARCHAR(200))
BEGIN
  INSERT INTO _vr (test_id, item, expected, actual, result)
  VALUES (p_id, p_item, p_expected, IFNULL(p_actual, 'NULL'), IF(p_expected <=> p_actual, 'PASS', 'FAIL'));
END$$

-- 执行一条 SQL，期望它以指定错误码失败（证明约束生效）
CREATE PROCEDURE _v_expect_err(IN p_id VARCHAR(8), IN p_item VARCHAR(100), IN p_sql VARCHAR(2000), IN p_errno INT)
BEGIN
  DECLARE v_errno INT DEFAULT 0;
  DECLARE v_msg VARCHAR(512) DEFAULT '';
  DECLARE CONTINUE HANDLER FOR SQLEXCEPTION
    GET DIAGNOSTICS CONDITION 1 v_errno = MYSQL_ERRNO, v_msg = MESSAGE_TEXT;
  SET @_v_sql = p_sql;
  PREPARE _v_st FROM @_v_sql;
  EXECUTE _v_st;
  DEALLOCATE PREPARE _v_st;
  INSERT INTO _vr (test_id, item, expected, actual, result)
  VALUES (p_id, p_item, CONCAT('error ', p_errno),
          IF(v_errno = 0, '未报错（非法数据被接受了）', CONCAT('error ', v_errno, ': ', LEFT(v_msg, 120))),
          IF(v_errno = p_errno, 'PASS', 'FAIL'));
END$$

-- 执行一条 SQL，期望它成功
CREATE PROCEDURE _v_expect_ok(IN p_id VARCHAR(8), IN p_item VARCHAR(100), IN p_sql VARCHAR(2000))
BEGIN
  DECLARE v_errno INT DEFAULT 0;
  DECLARE v_msg VARCHAR(512) DEFAULT '';
  DECLARE CONTINUE HANDLER FOR SQLEXCEPTION
    GET DIAGNOSTICS CONDITION 1 v_errno = MYSQL_ERRNO, v_msg = MESSAGE_TEXT;
  SET @_v_sql = p_sql;
  PREPARE _v_st FROM @_v_sql;
  EXECUTE _v_st;
  DEALLOCATE PREPARE _v_st;
  INSERT INTO _vr (test_id, item, expected, actual, result)
  VALUES (p_id, p_item, '成功',
          IF(v_errno = 0, '成功', CONCAT('error ', v_errno, ': ', LEFT(v_msg, 120))),
          IF(v_errno = 0, 'PASS', 'FAIL'));
END$$

DELIMITER ;

-- =============================================================================
-- S 组：结构检查
-- =============================================================================
CALL _v_check('S01', '表数量', '30',
  (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'));

CALL _v_check('S02', '非 InnoDB 引擎的表数量', '0',
  (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND ENGINE <> 'InnoDB'));

CALL _v_check('S03', '非 utf8mb4 排序规则的表数量', '0',
  (SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE' AND TABLE_COLLATION NOT LIKE 'utf8mb4%'));

CALL _v_check('S04', '外键数量', '59',
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS WHERE CONSTRAINT_SCHEMA = DATABASE()));

CALL _v_check('S05', '外键指向不存在的表', '0',
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS rc
     LEFT JOIN information_schema.TABLES t
       ON t.TABLE_SCHEMA = rc.UNIQUE_CONSTRAINT_SCHEMA AND t.TABLE_NAME = rc.REFERENCED_TABLE_NAME
    WHERE rc.CONSTRAINT_SCHEMA = DATABASE() AND t.TABLE_NAME IS NULL));

CALL _v_check('S06', '新增外键 fk_wq_file / fk_wq_merged', '2',
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME IN ('fk_wq_file', 'fk_wq_merged')));

CALL _v_check('S07', '唯一键数量（不含主键）', '16',
  (SELECT COUNT(DISTINCT TABLE_NAME, INDEX_NAME) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND NON_UNIQUE = 0 AND INDEX_NAME <> 'PRIMARY'));

CALL _v_check('S08', '冲刺关键索引存在（10 个）', '10',
  (SELECT COUNT(DISTINCT TABLE_NAME, INDEX_NAME) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND (TABLE_NAME, INDEX_NAME) IN (
      ('user', 'uk_user_phone'), ('student_profile', 'uk_profile_user'),
      ('question_kp', 'uk_question_kp'), ('paper_question', 'uk_paper_question'),
      ('wrong_category', 'uk_wc'), ('answer_record', 'uk_ar_batch_q'),
      ('wrong_question', 'idx_wq_student'), ('wrong_question', 'idx_wq_file'),
      ('question', 'idx_question_subject'), ('answer_record', 'idx_ar_student'))));

CALL _v_check('S09', '带软删除字段 deleted_at 的表', 'clazz,question,user,wrong_question',
  (SELECT GROUP_CONCAT(TABLE_NAME ORDER BY TABLE_NAME) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'deleted_at'));

CALL _v_check('S10', 'deleted_at 均为可空 DATETIME', '4',
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'deleted_at' AND DATA_TYPE = 'datetime' AND IS_NULLABLE = 'YES'));

CALL _v_check('S11', 'user.phone 长度（墓碑值需要）', '20',
  (SELECT CHARACTER_MAXIMUM_LENGTH FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'user' AND COLUMN_NAME = 'phone'));

CALL _v_check('S12', 'wrong_category.chapter 非空且默认"未分类"', 'NO/未分类',
  (SELECT CONCAT(IS_NULLABLE, '/', COLUMN_DEFAULT) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'wrong_category' AND COLUMN_NAME = 'chapter'));

-- MySQL 26.7 实测：外键列开头的首个索引（按 InnoDB 索引顺序）若第二列可为空，该外键不生效。
-- 这里列出所有命中该模式的外键，应为空
CALL _v_check('S13', '外键挂在"第二列可空"的组合索引上（会失效）', '(无)',
  (WITH idx AS (
     SELECT SUBSTRING_INDEX(t.NAME, '/', -1) AS tbl, i.INDEX_ID, f0.NAME AS col0, f1.NAME AS col1
       FROM information_schema.INNODB_TABLES t
       JOIN information_schema.INNODB_INDEXES i ON i.TABLE_ID = t.TABLE_ID
       JOIN information_schema.INNODB_FIELDS f0 ON f0.INDEX_ID = i.INDEX_ID AND f0.POS = 0
       LEFT JOIN information_schema.INNODB_FIELDS f1 ON f1.INDEX_ID = i.INDEX_ID AND f1.POS = 1
      WHERE t.NAME LIKE CONCAT(DATABASE(), '/%')
   ), first_idx AS (
     SELECT k.TABLE_NAME, k.CONSTRAINT_NAME, idx.col1,
            ROW_NUMBER() OVER (PARTITION BY k.TABLE_NAME, k.CONSTRAINT_NAME ORDER BY idx.INDEX_ID) AS rn
       FROM information_schema.KEY_COLUMN_USAGE k
       JOIN idx ON idx.tbl = k.TABLE_NAME AND idx.col0 = k.COLUMN_NAME
      WHERE k.TABLE_SCHEMA = DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL
   )
   SELECT IFNULL(GROUP_CONCAT(f.CONSTRAINT_NAME ORDER BY f.CONSTRAINT_NAME), '(无)')
     FROM first_idx f
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = DATABASE() AND c.TABLE_NAME = f.TABLE_NAME AND c.COLUMN_NAME = f.col1
    WHERE f.rn = 1 AND c.IS_NULLABLE = 'YES'));

-- =============================================================================
-- D 组：种子数据检查
-- =============================================================================
INSERT INTO _vr (test_id, item, expected, actual, result)
SELECT 'D01', CONCAT('种子行数 · ', t), CAST(e AS CHAR), CAST(a AS CHAR), IF(a = e, 'PASS', 'FAIL')
FROM (
            SELECT 'subject' AS t,            (SELECT COUNT(*) FROM `subject`) AS a,            3 AS e
  UNION ALL SELECT 'user',                    (SELECT COUNT(*) FROM `user`),                    3
  UNION ALL SELECT 'student_profile',         (SELECT COUNT(*) FROM `student_profile`),         1
  UNION ALL SELECT 'teacher_subject',         (SELECT COUNT(*) FROM `teacher_subject`),         1
  UNION ALL SELECT 'family_binding',          (SELECT COUNT(*) FROM `family_binding`),          1
  UNION ALL SELECT 'user_visibility',         (SELECT COUNT(*) FROM `user_visibility`),         1
  UNION ALL SELECT 'clazz',                   (SELECT COUNT(*) FROM `clazz`),                   1
  UNION ALL SELECT 'class_join_request',      (SELECT COUNT(*) FROM `class_join_request`),      0
  UNION ALL SELECT 'class_member',            (SELECT COUNT(*) FROM `class_member`),            1
  UNION ALL SELECT 'knowledge_point',         (SELECT COUNT(*) FROM `knowledge_point`),         14
  UNION ALL SELECT 'question',                (SELECT COUNT(*) FROM `question`),                30
  UNION ALL SELECT 'question_audit',          (SELECT COUNT(*) FROM `question_audit`),          1
  UNION ALL SELECT 'question_kp',             (SELECT COUNT(*) FROM `question_kp`),             30
  UNION ALL SELECT 'file_record',             (SELECT COUNT(*) FROM `file_record`),             2
  UNION ALL SELECT 'wrong_question',          (SELECT COUNT(*) FROM `wrong_question`),          4
  UNION ALL SELECT 'wrong_category',          (SELECT COUNT(*) FROM `wrong_category`),          2
  UNION ALL SELECT 'report',                  (SELECT COUNT(*) FROM `report`),                  2
  UNION ALL SELECT 'study_plan',              (SELECT COUNT(*) FROM `study_plan`),              1
  UNION ALL SELECT 'plan_task',               (SELECT COUNT(*) FROM `plan_task`),               3
  UNION ALL SELECT 'plan_checkin',            (SELECT COUNT(*) FROM `plan_checkin`),            1
  UNION ALL SELECT 'paper',                   (SELECT COUNT(*) FROM `paper`),                   1
  UNION ALL SELECT 'paper_student',           (SELECT COUNT(*) FROM `paper_student`),           1
  UNION ALL SELECT 'paper_question',          (SELECT COUNT(*) FROM `paper_question`),          4
  UNION ALL SELECT 'answer_record',           (SELECT COUNT(*) FROM `answer_record`),           4
  UNION ALL SELECT 'qa_record',               (SELECT COUNT(*) FROM `qa_record`),               1
  UNION ALL SELECT 'session',                 (SELECT COUNT(*) FROM `session`),                 2
  UNION ALL SELECT 'session_member',          (SELECT COUNT(*) FROM `session_member`),          4
  UNION ALL SELECT 'message',                 (SELECT COUNT(*) FROM `message`),                 3
  UNION ALL SELECT 'notification',            (SELECT COUNT(*) FROM `notification`),            4
  UNION ALL SELECT 'sms_code',                (SELECT COUNT(*) FROM `sms_code`),                1
) x;

CALL _v_check('D02', '演示账号密码为 BCrypt 哈希（$2a$10$，60 位）', '3',
  (SELECT COUNT(*) FROM `user` WHERE password_hash LIKE '$2a$10$%' AND CHAR_LENGTH(password_hash) = 60));

CALL _v_check('D03', 'wrong_category.cnt 与已确认错题数不一致的组', '0',
  (SELECT COUNT(*) FROM `wrong_category` wc
    WHERE wc.cnt <> (SELECT COUNT(*) FROM `wrong_question` w
                      WHERE w.student_id = wc.student_id AND w.subject_id = wc.subject_id
                        AND w.question_type = wc.type AND IFNULL(w.chapter, '未分类') = wc.chapter
                        AND w.recognize_status = 1 AND w.deleted_at IS NULL)));

CALL _v_check('D04', '有已确认错题却没有统计行的组', '0',
  (SELECT COUNT(*) FROM (
     SELECT DISTINCT w.student_id, w.subject_id, w.question_type, IFNULL(w.chapter, '未分类') AS ch
       FROM `wrong_question` w
      WHERE w.recognize_status = 1 AND w.deleted_at IS NULL) g
    WHERE NOT EXISTS (SELECT 1 FROM `wrong_category` wc
                       WHERE wc.student_id = g.student_id AND wc.subject_id = g.subject_id
                         AND wc.type = g.question_type AND wc.chapter = g.ch)));

CALL _v_check('D05', 'paper.total_score 与题目分值合计不一致', '0',
  (SELECT COUNT(*) FROM `paper` p
    WHERE p.total_score <> (SELECT IFNULL(SUM(pq.score), 0) FROM `paper_question` pq WHERE pq.paper_id = p.id)));

CALL _v_check('D06', 'paper_student.score 与作答得分合计不一致', '0',
  (SELECT COUNT(*) FROM `paper_student` ps
    WHERE ps.score <> (SELECT IFNULL(SUM(ar.score), 0) FROM `answer_record` ar
                        WHERE ar.paper_id = ps.paper_id AND ar.student_id = ps.student_id)));

CALL _v_check('D07', '班级题库题目缺 clazz_id', '0',
  (SELECT COUNT(*) FROM `question` WHERE source = 'CLASS' AND clazz_id IS NULL));

CALL _v_check('D08', '主知识点不是恰好 1 个的题目', '0',
  (SELECT COUNT(*) FROM `question` q
    WHERE (SELECT COUNT(*) FROM `question_kp` k WHERE k.question_id = q.id AND k.is_primary = 1) <> 1));

CALL _v_check('D09', 'question.kp_id 与主知识点不一致', '0',
  (SELECT COUNT(*) FROM `question` q
     JOIN `question_kp` k ON k.question_id = q.id AND k.is_primary = 1
    WHERE NOT (q.kp_id <=> k.kp_id)));

CALL _v_check('D10', 'question.chapter 与知识点顶层章名不一致', '0',
  (SELECT COUNT(*) FROM `question` q
     JOIN `knowledge_point` k ON k.id = q.kp_id
     LEFT JOIN `knowledge_point` pk ON pk.id = k.parent_id
    WHERE q.chapter <> IF(k.parent_id IS NULL, k.name, pk.name)));

CALL _v_check('D11', '题目科目与知识点科目不一致', '0',
  (SELECT COUNT(*) FROM `question` q JOIN `knowledge_point` k ON k.id = q.kp_id
    WHERE q.subject_id <> k.subject_id));

CALL _v_check('D12', '选择题 / 多选题选项不是合法 JSON', '0',
  (SELECT COUNT(*) FROM `question`
    WHERE type IN ('CHOICE', 'MULTI') AND (options IS NULL OR JSON_VALID(options) = 0)));

CALL _v_check('D13', '错题科目与原题科目不一致', '0',
  (SELECT COUNT(*) FROM `wrong_question` w JOIN `question` q ON q.id = w.question_id
    WHERE NOT (w.subject_id <=> q.subject_id)));

CALL _v_check('D14', '错题本可见错题数（已确认且未删除）', '3',
  (SELECT COUNT(*) FROM `wrong_question` WHERE student_id = 1 AND recognize_status = 1 AND deleted_at IS NULL));

-- =============================================================================
-- B / C 组：行为测试（事务内执行，最后回滚）
-- =============================================================================
START TRANSACTION;

-- B 组：非法数据必须被拒绝
CALL _v_expect_err('B01', '重复手机号被唯一键拒绝',
  'INSERT INTO `user` (phone, password_hash, role) VALUES (''13800000001'', ''x'', ''STUDENT'')', 1062);
CALL _v_expect_err('B02', '错题指向不存在的学生被外键拒绝',
  'INSERT INTO `wrong_question` (student_id, source) VALUES (999999, ''MANUAL'')', 1452);
CALL _v_expect_err('B03', '错题指向不存在的原图被外键拒绝（新外键）',
  'INSERT INTO `wrong_question` (student_id, source, file_id) VALUES (1, ''PHOTO'', 999999)', 1452);
CALL _v_expect_err('B04', '错题合并来源不存在被外键拒绝（新外键）',
  'INSERT INTO `wrong_question` (student_id, source, merged_from_id) VALUES (1, ''MANUAL'', 999999)', 1452);
CALL _v_expect_err('B05', '重复的题目-知识点关联被拒绝',
  'INSERT INTO `question_kp` (question_id, kp_id) VALUES (1, 3)', 1062);
CALL _v_expect_err('B06', '同一试卷重复加入同一题被拒绝',
  'INSERT INTO `paper_question` (paper_id, question_id) VALUES (1, 1)', 1062);
CALL _v_expect_err('B07', '同一学生第二份档案被拒绝',
  'INSERT INTO `student_profile` (user_id) VALUES (1)', 1062);
CALL _v_expect_err('B08', '上级知识点不存在被外键拒绝',
  'INSERT INTO `knowledge_point` (subject_id, parent_id, name) VALUES (1, 999999, ''x'')', 1452);
CALL _v_expect_err('B09', '题目指向不存在的班级被外键拒绝',
  'INSERT INTO `question` (subject_id, type, stem, answer, source, clazz_id) VALUES (1, ''CHOICE'', ''x'', ''A'', ''CLASS'', 999999)', 1452);
CALL _v_expect_err('B10', '同一批次重复提交同一题被拒绝（提交幂等）',
  'INSERT INTO `answer_record` (student_id, paper_id, question_id, answer, batch_no) VALUES (1, 1, 1, ''A'', ''b20260920-01'')', 1062);
CALL _v_expect_err('B11', '物理删除有关联数据的用户被拒绝',
  'DELETE FROM `user` WHERE id = 1', 1451);
CALL _v_expect_err('B12', '可见范围指向不存在的学生被外键拒绝',
  'INSERT INTO `user_visibility` (student_id, scope_json) VALUES (999999, ''{}'')', 1452);
CALL _v_expect_err('B13', '同一学生第二条"默认可见范围"被拒绝',
  'INSERT INTO `user_visibility` (student_id, parent_id, scope_json) VALUES (1, NULL, ''{}'')', 1062);
CALL _v_expect_err('B14', '错题改挂到不存在的学生被外键拒绝（UPDATE）',
  'UPDATE `wrong_question` SET student_id = 999999 WHERE id = 1', 1452);

-- C01 错题计数 upsert：已有组 +1
CALL _v_expect_ok('C01a', '错题计数 upsert 执行',
  'INSERT INTO `wrong_category` (student_id, subject_id, type, chapter, cnt) VALUES (1, 1, ''FILL'', ''一元二次方程'', 1) ON DUPLICATE KEY UPDATE cnt = cnt + 1');
CALL _v_check('C01b', 'upsert 后该组仍只有 1 行、cnt 由 2 变 3', '1/3',
  (SELECT CONCAT(COUNT(*), '/', MAX(cnt)) FROM `wrong_category`
    WHERE student_id = 1 AND subject_id = 1 AND type = 'FILL' AND chapter = '一元二次方程'));

-- C02 未标注章节的错题：两次 upsert 只产生 1 行（chapter 不再为 NULL）
CALL _v_expect_ok('C02a', '未分类错题第 1 次 upsert',
  'INSERT INTO `wrong_category` (student_id, subject_id, type, cnt) VALUES (1, 2, ''CHOICE'', 1) ON DUPLICATE KEY UPDATE cnt = cnt + 1');
CALL _v_expect_ok('C02b', '未分类错题第 2 次 upsert',
  'INSERT INTO `wrong_category` (student_id, subject_id, type, cnt) VALUES (1, 2, ''CHOICE'', 1) ON DUPLICATE KEY UPDATE cnt = cnt + 1');
CALL _v_check('C02c', '未分类组只有 1 行、cnt = 2、chapter = 未分类', '1/2/未分类',
  (SELECT CONCAT(COUNT(*), '/', MAX(cnt), '/', MAX(chapter)) FROM `wrong_category`
    WHERE student_id = 1 AND subject_id = 2 AND type = 'CHOICE'));

-- C03 软删除：删除后错题本不可见，恢复后重新可见
UPDATE `wrong_question` SET deleted_at = NOW() WHERE id = 1;
CALL _v_check('C03a', '软删除 1 条后错题本可见数', '2',
  (SELECT COUNT(*) FROM `wrong_question` WHERE student_id = 1 AND recognize_status = 1 AND deleted_at IS NULL));
CALL _v_check('C03b', '软删除的行仍在表中（可恢复）', '1',
  (SELECT COUNT(*) FROM `wrong_question` WHERE id = 1 AND deleted_at IS NOT NULL));
UPDATE `wrong_question` SET deleted_at = NULL WHERE id = 1;
CALL _v_check('C03c', '恢复后错题本可见数', '3',
  (SELECT COUNT(*) FROM `wrong_question` WHERE student_id = 1 AND recognize_status = 1 AND deleted_at IS NULL));

-- C04 注销释放手机号：改写为墓碑值后，原号码可以重新注册
UPDATE `user` SET phone = CONCAT('D', id), deleted_at = NOW(), token_version = token_version + 1 WHERE id = 3;
CALL _v_expect_ok('C04a', '原手机号重新注册成功',
  'INSERT INTO `user` (phone, password_hash, role) VALUES (''13700000003'', ''x'', ''PARENT'')');
CALL _v_check('C04b', '注销账号的手机号已变为墓碑值', 'D3',
  (SELECT phone FROM `user` WHERE id = 3));

-- C05 utf8mb4 往返：数学符号、中文标点、emoji 存取不变
INSERT INTO `question` (id, subject_id, type, stem, answer, source)
VALUES (900001, 1, 'FILL', '√2 ≈ 1.414，Δ＜0 时无实根 😀', 'x', 'PUBLIC');
CALL _v_check('C05', 'utf8mb4 字符往返一致', '√2 ≈ 1.414，Δ＜0 时无实根 😀',
  (SELECT stem FROM `question` WHERE id = 900001));

-- 回滚会连带撤销 _vr 中的结果：先存成 JSON，回滚后整表写回
SET @_v_keep = (SELECT JSON_ARRAYAGG(JSON_OBJECT('seq', seq, 't', test_id, 'i', item, 'e', expected, 'a', actual, 'r', result)) FROM _vr);
ROLLBACK;
DELETE FROM _vr;
INSERT INTO _vr (seq, test_id, item, expected, actual, result)
SELECT j.seq, j.t, j.i, j.e, j.a, j.r
  FROM JSON_TABLE(@_v_keep, '$[*]' COLUMNS (
         seq INT PATH '$.seq', t VARCHAR(8) PATH '$.t', i VARCHAR(100) PATH '$.i',
         e VARCHAR(60) PATH '$.e', a VARCHAR(200) PATH '$.a', r VARCHAR(4) PATH '$.r')) AS j;

-- =============================================================================
-- R 组：回滚后复查
-- =============================================================================
CALL _v_check('R01', '回滚后用户数恢复为 3', '3', (SELECT COUNT(*) FROM `user`));
CALL _v_check('R02', '回滚后测试题已不存在', '0', (SELECT COUNT(*) FROM `question` WHERE id = 900001));
CALL _v_check('R03', '回滚后错题统计恢复', '2/3',
  (SELECT CONCAT(COUNT(*), '/', SUM(cnt)) FROM `wrong_category`));

-- =============================================================================
-- 查询计划（不计入 PASS/FAIL，供人工确认走了索引：key 列不应为 NULL）
-- =============================================================================
EXPLAIN SELECT id, stem_snapshot, mastery_status FROM `wrong_question`
 WHERE student_id = 1 AND deleted_at IS NULL AND recognize_status = 1
 ORDER BY first_at DESC LIMIT 20;

EXPLAIN SELECT id FROM `question`
 WHERE subject_id = 1 AND type = 'CHOICE' AND difficulty BETWEEN 2 AND 3 AND deleted_at IS NULL;

-- =============================================================================
-- 结果汇总
-- =============================================================================
SELECT COUNT(*) AS total, SUM(result = 'PASS') AS passed, SUM(result = 'FAIL') AS failed FROM _vr;
SELECT test_id, item, expected, actual, result FROM _vr ORDER BY seq;

DROP PROCEDURE IF EXISTS _v_check;
DROP PROCEDURE IF EXISTS _v_expect_err;
DROP PROCEDURE IF EXISTS _v_expect_ok;
DROP TEMPORARY TABLE IF EXISTS _vr;
